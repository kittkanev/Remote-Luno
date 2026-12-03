package com.remoteluno.app;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

public final class UpdateFiles extends ContentProvider {
    static final String APK="remote-luno-update.apk";
    static final String MIME="application/vnd.android.package-archive";
    static Uri uri(Context c){return new Uri.Builder().scheme("content")
        .authority(c.getPackageName()+".update").appendPath(APK).build();}
    @Override public boolean onCreate(){return true;}
    private File path(Uri u){
        if(!uri(getContext()).equals(u))throw new IllegalArgumentException("Unknown update URI");
        return new File(getContext().getCacheDir(),APK);
    }
    @Override public String getType(Uri u){path(u);return MIME;}
    @Override public ParcelFileDescriptor openFile(Uri u,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException();
        return ParcelFileDescriptor.open(path(u),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String order){
        File f=path(u);
        String[] cols=p==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:p;
        MatrixCursor c=new MatrixCursor(cols);
        Object[] values=new Object[cols.length];
        for(int i=0;i<cols.length;i++){
            if(OpenableColumns.SIZE.equals(cols[i]))values[i]=f.length();
            if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))values[i]=APK;
        }
        c.addRow(values);return c;
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
