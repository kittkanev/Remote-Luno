package com.remoteluno.app;

import android.content.ContentResolver;
import android.graphics.*;
import android.graphics.pdf.*;
import android.net.Uri;
import android.os.*;
import android.print.*;
import android.print.pdf.PrintedPdfDocument;
import java.io.*;
import java.util.ArrayList;
import java.util.concurrent.*;

final class PrintFiles extends PrintDocumentAdapter {
    private final ContentResolver resolver;
    private final Uri uri;
    private final boolean photo;
    private final File cache;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private PrintAttributes attributes;
    private File pdf;
    private int count;

    @Override public void onLayout(PrintAttributes old,PrintAttributes next,
            CancellationSignal cancel,LayoutResultCallback cb,Bundle extras){
        attributes=next;
        io.execute(()->{
            try {
                check(cancel);
                if(photo) count=1;
                else {
                    if(pdf==null) loadPdf(cancel);
                    try(PdfRenderer reader=pdfRenderer()) {count=reader.getPageCount();}
                    if(count<1 || count>250) throw new IOException("Поддерживаются PDF от 1 до 250 страниц.");
                }
                PrintDocumentInfo info=new PrintDocumentInfo.Builder(photo?"Remote Luno.jpg":"Remote Luno.pdf")
                    .setContentType(photo?PrintDocumentInfo.CONTENT_TYPE_PHOTO:PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(count).build();
                ui.post(()->{if(cancel.isCanceled())cb.onLayoutCancelled();else cb.onLayoutFinished(info,!next.equals(old));});
            }catch(OperationCanceledException e){ui.post(cb::onLayoutCancelled);}
            catch(IOException|RuntimeException e){ui.post(()->cb.onLayoutFailed("Не удалось открыть файл. Проверь тип, размер и защиту PDF."));}
        });
    }
    @Override public void onWrite(PageRange[] requested,ParcelFileDescriptor destination,
            CancellationSignal cancel,WriteResultCallback cb){
        PrintAttributes config=attributes;
        io.execute(()->{
            ArrayList<PageRange> done=new ArrayList<>();
            PrintedPdfDocument document=null;
            try(OutputStream stream=new ParcelFileDescriptor.AutoCloseOutputStream(destination);
                PdfRenderer reader=photo?null:pdfRenderer()){
                document=new PrintedPdfDocument(context,config);
                check(cancel);
                for(int i=0;i<count;i++){
                    if(!requested(i,requested))continue;
                    check(cancel);
                    PdfDocument.Page page=document.startPage(i);
                    try{
                        Rect bounds=page.getInfo().getContentRect();
                        Bitmap bitmap=photo?loadPhoto():renderPage(reader,i,bounds);
                        try {
                            RectF fit=fit(bitmap,bounds);
                            page.getCanvas().drawColor(Color.WHITE);
                            page.getCanvas().drawBitmap(bitmap,null,fit,new Paint(Paint.FILTER_BITMAP_FLAG));
                        } finally {bitmap.recycle();}
                    } finally {document.finishPage(page);}
                    done.add(new PageRange(i,i));
                }
                check(cancel);
                if(done.isEmpty()) throw new IOException("Нет выбранных страниц.");
                document.writeTo(stream);
                ui.post(()->{
                    if(cancel.isCanceled())cb.onWriteCancelled();
                    else cb.onWriteFinished(done.toArray(new PageRange[0]));
                });
            }catch(OperationCanceledException e){ui.post(cb::onWriteCancelled);}
            catch(IOException|RuntimeException|OutOfMemoryError e){ui.post(()->cb.onWriteFailed("Не удалось подготовить страницы для печати."));}
            finally{if(document!=null)document.close();}
        });
    }
    private final android.content.Context context;
    PrintFiles(android.content.Context context,Uri uri,boolean photo){
        this.context=context.getApplicationContext();
        this.resolver=this.context.getContentResolver();this.uri=uri;this.photo=photo;this.cache=this.context.getCacheDir();
    }
    private PdfRenderer pdfRenderer() throws IOException {
        ParcelFileDescriptor file=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);
        try{return new PdfRenderer(file);}catch(IOException|RuntimeException e){file.close();throw e;}
    }
    private void loadPdf(CancellationSignal cancel) throws IOException {
        File tmp=File.createTempFile("luno-print-", ".pdf",cache);
        boolean ok=false;
        try(InputStream input=open();OutputStream output=new FileOutputStream(tmp)){
            byte[] b=new byte[32768]; int n;long written=0;
            while((n=input.read(b))!=-1) {
                check(cancel);
                written+=n;
                if(written>50L*1024*1024)throw new IOException("PDF больше 50 МБ.");
                output.write(b,0,n);
            }
            ok=true;
        } finally {if(!ok)tmp.delete();}
        pdf=tmp;
    }
    private InputStream open() throws IOException {
        InputStream input=resolver.openInputStream(uri);
        if(input==null)throw new IOException("Файл недоступен.");
        return input;
    }
    private Bitmap loadPhoto() throws IOException {
        if(Build.VERSION.SDK_INT>=28){
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri),(decoder,info,source)->{
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                android.util.Size size=info.getSize();
                float scale=Math.min(1f,2300f/Math.max(size.getWidth(),size.getHeight()));
                decoder.setTargetSize(Math.max(1,Math.round(size.getWidth()*scale)),Math.max(1,Math.round(size.getHeight()*scale)));
            });
        }
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        try(InputStream input=open()){BitmapFactory.decodeStream(input,null,opts);}
        if(opts.outWidth<=0||opts.outHeight<=0)throw new IOException("Неизвестный формат.");
        opts.inSampleSize=1;
        while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>2300)opts.inSampleSize*=2;
        opts.inJustDecodeBounds=false;
        try(InputStream input=open()){
            Bitmap image=BitmapFactory.decodeStream(input,null,opts);
            if(image==null)throw new IOException("Неизвестный формат.");
            return image;
        }
    }
    private static Bitmap renderPage(PdfRenderer reader,int i,Rect content){
        try(PdfRenderer.Page page=reader.openPage(i)){
            float scale=Math.min(2300f/Math.max(page.getWidth(),page.getHeight()),
                3f*Math.min((float)content.width()/page.getWidth(),(float)content.height()/page.getHeight()));
            int width=Math.max(1,Math.round(page.getWidth()*scale)),height=Math.max(1,Math.round(page.getHeight()*scale));
            Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            image.eraseColor(Color.WHITE);
            page.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            return image;
        }
    }
    private static RectF fit(Bitmap b,Rect bounds) {
        float s=Math.min((float)bounds.width()/b.getWidth(),(float)bounds.height()/b.getHeight());
        float w=b.getWidth()*s,h=b.getHeight()*s;
        float x=bounds.exactCenterX()-w/2,y=bounds.exactCenterY()-h/2;
        return new RectF(x,y,x+w,y+h);
    }
    private static boolean requested(int i,PageRange[] ranges){
        for(PageRange r:ranges)if(r.getStart()<=i&&i<=r.getEnd())return true;
        return false;
    }
    private static void check(CancellationSignal cancel){if(cancel.isCanceled())throw new OperationCanceledException();}
    @Override public void onFinish() {io.execute(()->{if(pdf!=null){pdf.delete();pdf=null;}});io.shutdown();}
}
