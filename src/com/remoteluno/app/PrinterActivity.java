package com.remoteluno.app;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.net.nsd.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static android.view.ViewGroup.LayoutParams.*;

public final class PrinterActivity extends Activity {
    private static final int PICK=951;
    private static final int BG=0xff0e0e11, FG=0xfffff7ee, MUTED=0xffd0c3ba, ACCENT=0xffffa365;
    private NsdManager nsd;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final List<NsdManager.DiscoveryListener> discovery=new ArrayList<>();
    private final Map<String,NsdServiceInfo> entries=new LinkedHashMap<>();
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout list,settings;
    private TextView status,fileLine;
    private Button submit,refresh;
    private Spinner copies,media,sides,color;
    private EditText pages;
    private Ipp.Endpoint endpoint;
    private Ipp.Reply capabilities;
    private NsdServiceInfo chosen;
    private Uri file;
    private String mime;
    private int generation, selection;
    private boolean resolving, printing;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);nsd=getSystemService(NsdManager.class);
        ScrollView scroll=new ScrollView(this);LinearLayout page=column();
        page.setBackgroundColor(BG);scroll.setBackgroundColor(BG);scroll.addView(page);
        page.setOnApplyWindowInsetsListener((v,i)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(dp(18)+a.left,dp(14)+a.top,dp(18)+a.right,dp(24)+a.bottom);
            } else v.setPadding(dp(18),dp(14),dp(18),dp(24));
            return i;
        });
        setContentView(scroll);page.requestApplyInsets();
        page.addView(label("Принтеры",29,FG));
        page.addView(label("Только устройства твоей локальной сети. Выбери модель для проверки.",15,MUTED));
        page.addView(button("Найти принтеры",this::scan));
        list=column();page.addView(list);
        status=label("Поиск запускается вручную.",16,FG);page.addView(status);
        refresh=button("Проверить ещё раз",()->{if(chosen!=null)resolve(chosen);});
        refresh.setEnabled(false);page.addView(refresh);
        settings=column();page.addView(settings);
        page.addView(button("Выбрать PDF или JPEG",this::pick));
        fileLine=label("Файл не выбран",14,MUTED);page.addView(fileLine);
        submit=button("Проверить задание",this::confirm);
        submit.setEnabled(false);page.addView(submit);
        page.addView(label("Если формат или параметр не поддерживается напрямую, попробуй системную печать в меню приложения.",14,MUTED));
    }
    private int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private TextView label(String name,int size,int c){
        TextView t=new TextView(this);t.setText(name);t.setTextSize(size);t.setTextColor(c);
        t.setPadding(0,dp(8),0,dp(6));return t;
    }
    private Button button(String text,Runnable action){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(ACCENT);
        b.setMinHeight(dp(48));b.setPadding(dp(12),0,dp(12),0);b.setOnClickListener(v->action.run());
        Glass.button(b);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        lp.bottomMargin=dp(8);b.setLayoutParams(lp);return b;
    }
    private void stop(){
        ++generation;
        if(nsd!=null)for(NsdManager.DiscoveryListener l:discovery)
            try{nsd.stopServiceDiscovery(l);}catch(RuntimeException ignored){}
        discovery.clear();
    }
    @Override protected void onStop(){super.onStop();stop();}
    @Override protected void onDestroy(){super.onDestroy();++selection;io.shutdownNow();}
    private static String key(NsdServiceInfo service){
        return service.getServiceType()+"/"+service.getServiceName();
    }
    private void scan(){
        if(printing||resolving)return;
        stop();entries.clear();chosen=null;++selection;reset();render();
        status.setText("Ищу принтеры IPP/IPPS…");
        if(nsd==null){status.setText("Поиск устройств недоступен на этом телефоне");return;}
        int run=generation;
        for(String type:new String[]{"_ipps._tcp.","_ipp._tcp."}){
            NsdManager.DiscoveryListener listener=new NsdManager.DiscoveryListener(){
                public void onDiscoveryStarted(String t){}
                public void onDiscoveryStopped(String t){}
                public void onStopDiscoveryFailed(String t,int c){}
                public void onStartDiscoveryFailed(String t,int c){ui.post(()->{
                    if(run==generation&&entries.isEmpty())status.setText("Поиск частично недоступен. Проверь Wi-Fi и разрешения.");
                });}
                public void onServiceFound(NsdServiceInfo info){ui.post(()->{
                    if(run==generation&&entries.size()<40){entries.put(key(info),info);render();}
                });}
                public void onServiceLost(NsdServiceInfo info){ui.post(()->{
                    if(run!=generation)return;
                    entries.remove(key(info));render();
                    if(!printing&&chosen!=null&&key(chosen).equals(key(info))){
                        ++selection;reset();status.setText("Нет связи • принтер больше не объявляется в сети");
                    }
                });}
            };
            try{nsd.discoverServices(type,NsdManager.PROTOCOL_DNS_SD,listener);discovery.add(listener);}
            catch(RuntimeException ignored){status.setText("Не удалось запустить поиск. Проверь Wi-Fi и разрешения.");}
        }
        ui.postDelayed(()->{if(run==generation){
            stop();
            if(chosen==null)status.setText(entries.isEmpty()?"Совместимые принтеры не найдены":"Выбери принтер для проверки");
        }},12000);
    }
    private void render(){
        list.removeAllViews();
        for(NsdServiceInfo info:entries.values())
            list.addView(button(info.getServiceName().replaceAll("[\\p{Cntrl}\\p{Cf}]","").trim()+
                (info.getServiceType().startsWith("_ipps")?" • IPPS":" • IPP"),()->resolve(info)));
    }
    private void reset(){endpoint=null;capabilities=null;settings.removeAllViews();updateSubmit();}
    private void resolve(NsdServiceInfo info){
        if(printing||resolving||nsd==null)return;
        reset();chosen=info;resolving=true;refresh.setEnabled(false);
        status.setText("Проверяю состояние…");int token=++selection;
        try{
            nsd.resolveService(info,new NsdManager.ResolveListener(){
                public void onResolveFailed(NsdServiceInfo s,int c){ui.post(()->{
                    resolving=false;
                    if(token==selection&&!isDestroyed())unavailable();
                });}
                public void onServiceResolved(NsdServiceInfo s){ui.post(()->{
                    resolving=false;
                    if(token!=selection||isDestroyed())return;
                    refresh.setEnabled(true);
                    final Ipp.Endpoint ep;
                    try{
                        byte[] path=s.getAttributes().get("rp");
                        ep=new Ipp.Endpoint(s.getHost(),s.getPort(),path==null?"ipp/print":
                            new String(path,java.nio.charset.StandardCharsets.UTF_8),info.getServiceType().startsWith("_ipps"));
                    }catch(IOException|RuntimeException e){unavailable();return;}
                    io.execute(()->{
                        try{
                            Ipp.Reply result=Ipp.query(ep);
                            ui.post(()->{
                                if(isDestroyed()||token!=selection)return;
                                endpoint=ep;capabilities=result;
                                String reasons=result.reasons();
                                status.setText(result.status()+(reasons.isEmpty()?"":" • "+reasons)+
                                    (result.flag("printer-is-accepting-jobs",true)?"":" • задания не принимаются"));
                                fill();updateSubmit();
                            });
                        }catch(IOException|RuntimeException e){ui.post(()->{if(!isDestroyed()&&token==selection)unavailable();});}
                    });
                });}
            });
        }catch(RuntimeException e){resolving=false;unavailable();}
    }
    private void unavailable(){
        reset();refresh.setEnabled(chosen!=null);
        status.setText("Нет подтверждённого статуса. Проверь сеть, поддержку IPP и сертификат IPPS.");
    }
    private Spinner spinner(String name,List<String> allowed){
        settings.addView(label(name,15,FG));Spinner result=new Spinner(this);
        List<String> options=new ArrayList<>();options.add("По умолчанию");options.addAll(allowed);
        ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,options);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        result.setAdapter(a);result.setMinimumHeight(dp(48));settings.addView(result);return result;
    }
    private Spinner choice(String title,String name){
        List<String> values=capabilities.options(name+"-supported");
        return capabilities.supported(name)&&!values.isEmpty()?spinner(title,values):null;
    }
    private void fill(){
        settings.removeAllViews();copies=null;pages=null;
        if(capabilities.copies()>1){
            List<String> options=new ArrayList<>();
            for(int i=1;i<=capabilities.copies();i++)options.add(Integer.toString(i));
            copies=spinner("Копии",options);
        }
        media=choice("Бумага","media");sides=choice("Стороны","sides");color=choice("Цвет","print-color-mode");
        if(capabilities.supported("page-ranges")&&capabilities.flag("page-ranges-supported",false)){
            settings.addView(label("Страницы PDF (один диапазон)",15,FG));
            pages=new EditText(this);pages.setSingleLine(true);pages.setHint("Все • например 2-5");
            settings.addView(pages);
        }
    }
    private void pick(){
        if(printing)return;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/pdf","image/jpeg"});
        try{startActivityForResult(intent,PICK);}
        catch(ActivityNotFoundException e){status.setText("Не удалось открыть выбор файлов");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK||result!=RESULT_OK||data==null||data.getData()==null||
            !"content".equals(data.getData().getScheme()))return;
        Uri uri=data.getData();String type=getContentResolver().getType(uri);
        if(!"application/pdf".equals(type)&&!"image/jpeg".equals(type)){fileLine.setText("Выбери PDF или JPEG");return;}
        file=uri;mime=type;updateSubmit();
    }
    private void updateSubmit(){
        submit.setEnabled(!printing&&file!=null&&endpoint!=null&&capabilities!=null&&
            capabilities.flag("printer-is-accepting-jobs",true)&&
            capabilities.options("document-format-supported").contains(mime));
        if(file!=null)fileLine.setText(capabilities!=null&&!capabilities.options("document-format-supported").contains(mime)
            ?"Выбранный формат не поддерживается этим принтером напрямую":
            "application/pdf".equals(mime)?"Выбран PDF":"Выбрано JPEG-изображение");
    }
    private static void option(Map<String,String> opts,String key,Spinner spinner){
        if(spinner!=null&&spinner.getSelectedItemPosition()>0)opts.put(key,(String)spinner.getSelectedItem());
    }
    private void confirm(){
        if(printing||!submit.isEnabled())return;
        Ipp.Endpoint target=endpoint;Uri document=file;String format=mime;int token=selection;
        int quantity=copies==null||copies.getSelectedItemPosition()==0?1:copies.getSelectedItemPosition();
        Map<String,String> opts=new LinkedHashMap<>();
        option(opts,"media",media);option(opts,"sides",sides);option(opts,"print-color-mode",color);
        if(pages!=null&&pages.length()>0){
            String range=pages.getText().toString().trim();
            if(!"application/pdf".equals(format)||!Ipp.validPages(range)){
                pages.setError("Укажи диапазон PDF, например 2-5");return;
            }
            opts.put("page-ranges",range);
        }
        boolean insecure=target.url.getProtocol().equals("http");
        new AlertDialog.Builder(this).setTitle("Отправить на печать?")
            .setMessage(chosen.getServiceName()+"\nКопий: "+quantity+(insecure?
                "\nСоединение IPP не шифруется. Печатай только в доверенной сети.":"\nСоединение IPPS проверяет сертификат."))
            .setNegativeButton("Отмена",null).setPositiveButton("Напечатать",(d,w)->{
                if(token==selection&&!printing&&endpoint==target)send(target,document,format,quantity,opts);
            }).show();
    }
    private void send(Ipp.Endpoint target,Uri uri,String format,int quantity,Map<String,String> opts){
        printing=true;updateSubmit();status.setText("Подготавливаю файл…");
        io.execute(()->{
            File tmp=null;String message;boolean started=false;
            try{
                tmp=File.createTempFile("luno-local-print-", ".doc",getCacheDir());
                try(InputStream in=getContentResolver().openInputStream(uri);
                    OutputStream out=new FileOutputStream(tmp)){
                    if(in==null)throw new IOException("Файл недоступен");
                    byte[] buf=new byte[32768];long bytes=0;
                    for(int n;(n=in.read(buf))!=-1;){
                        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        bytes+=n;if(bytes>Ipp.MAX_DOCUMENT)throw new IOException("Файл больше 25 МБ");
                        out.write(buf,0,n);
                    }
                }
                started=true;
                Ipp.Reply job=Ipp.submit(target,tmp,format,quantity,opts);
                int id=job.integer("job-id",0);
                message="Принтер принял задание"+(id>0?" №"+id:".");
            }catch(IOException|RuntimeException e){
                message=started?"Отправка не подтверждена. Проверь очередь принтера перед повтором.":
                    "Не удалось подготовить файл. Максимальный размер: 25 МБ.";
            }finally{if(tmp!=null)tmp.delete();}
            final String result=message;
            ui.post(()->{if(!isDestroyed()){printing=false;status.setText(result);updateSubmit();}});
        });
    }
}
