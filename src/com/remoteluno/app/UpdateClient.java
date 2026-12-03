package com.remoteluno.app;

import android.content.*;
import android.content.pm.*;
import android.os.Build;
import java.io.*;
import java.util.*;

final class UpdateClient {
    static final String RELEASES=PublicUpdate.REPO+"/releases/latest";
    private static final Object DOWNLOAD_LOCK=new Object();
    final Context ctx;
    final SharedPreferences settings;
    UpdateClient(Context ctx){
        this.ctx=ctx.getApplicationContext();
        settings=this.ctx.getSharedPreferences("updates",Context.MODE_PRIVATE);
        if(settings.contains("encrypted-token"))settings.edit().remove("encrypted-token").apply();
    }
    PackageInfo installed() throws PackageManager.NameNotFoundException{
        return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(),sigFlag());
    }
    private static int sigFlag(){
        return Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
    }
    private static long code(PackageInfo p){
        return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
    }
    PublicUpdate.Release lookup()throws Exception{
        return PublicUpdate.lookup(installed().versionName);
    }
    void download(PublicUpdate.Release release)throws Exception{
        synchronized(DOWNLOAD_LOCK){
            File tmp=File.createTempFile("luno-download-", ".apk",ctx.getCacheDir());
            try{
                PublicUpdate.download(release,tmp);
                if(!validUpgrade(tmp,release.version))
                    throw new IOException("APK не прошёл проверку пакета, подписи или версии.");
                File published=new File(ctx.getCacheDir(),UpdateFiles.APK);
                if(!tmp.renameTo(published))throw new IOException("Не удалось сохранить обновление.");
            }finally{if(tmp.isFile())tmp.delete();}
        }
    }
    boolean ready(){
        synchronized(DOWNLOAD_LOCK){
            try{return validUpgrade(new File(ctx.getCacheDir(),UpdateFiles.APK),null);}
            catch(Exception e){return false;}
        }
    }
    private boolean validUpgrade(File f,String version)throws PackageManager.NameNotFoundException{
        if(!f.isFile()||f.length()>PublicUpdate.APK_MAX)return false;
        PackageInfo candidate=ctx.getPackageManager().getPackageArchiveInfo(f.getPath(),sigFlag());
        PackageInfo old=installed();
        if(candidate==null||!old.packageName.equals(candidate.packageName)||code(candidate)<=code(old))return false;
        if(version!=null&&!version.equals(candidate.versionName))return false;
        android.content.pm.Signature[] from=signers(candidate),to=signers(old);
        return from!=null&&to!=null&&from.length>0&&new HashSet<>(Arrays.asList(from)).equals(new HashSet<>(Arrays.asList(to)));
    }
    private static android.content.pm.Signature[] signers(PackageInfo p){
        return Build.VERSION.SDK_INT>=28?(p.signingInfo==null?null:p.signingInfo.getApkContentsSigners()):p.signatures;
    }
}
