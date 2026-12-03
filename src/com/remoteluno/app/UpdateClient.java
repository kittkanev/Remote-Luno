package com.remoteluno.app;

import android.content.*;
import android.content.pm.*;
import android.os.Build;
import android.security.keystore.*;
import android.util.Base64;
import org.json.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

final class UpdateClient {
    static final String RELEASES="https://github.com/kittkanev/Remote-Luno/releases/latest";
    private static final String API="https://api.github.com/repos/kittkanev/Remote-Luno/releases/";
    private static final String KEY="remote-luno-update-token", TOKEN="encrypted-token";
    private static final int APK_MAX=20*1024*1024;
    private static final Object DOWNLOAD_LOCK=new Object();
    final Context ctx;
    final SharedPreferences settings;
    static final class Release {
        final String version,digest;
        final long asset,size;
        Release(String version,String digest,long asset,long size){
            this.version=version;this.digest=digest;this.asset=asset;this.size=size;
        }
    }
    UpdateClient(Context ctx){
        this.ctx=ctx.getApplicationContext();
        settings=this.ctx.getSharedPreferences("updates",Context.MODE_PRIVATE);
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
    void saveToken(String token)throws GeneralSecurityException,IOException{
        token=token.trim();
        if(token.isEmpty()){settings.edit().remove(TOKEN).apply();return;}
        if(!token.matches("[A-Za-z0-9_]{20,300}"))throw new GeneralSecurityException("Неподходящий формат токена.");
        KeyStore store=keystore();
        SecretKey key;
        if(!store.containsAlias(KEY)){
            KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            gen.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            key=gen.generateKey();
        }else key=(SecretKey)store.getKey(KEY,null);
        Cipher enc=Cipher.getInstance("AES/GCM/NoPadding");enc.init(Cipher.ENCRYPT_MODE,key);
        String v=Base64.encodeToString(enc.getIV(),Base64.NO_WRAP)+"."
            +Base64.encodeToString(enc.doFinal(token.getBytes(StandardCharsets.US_ASCII)),Base64.NO_WRAP);
        settings.edit().putString(TOKEN,v).apply();
    }
    boolean hasToken(){return settings.contains(TOKEN);}
    private String token()throws GeneralSecurityException,IOException{
        String encoded=settings.getString(TOKEN,"");
        if(encoded.isEmpty())return "";
        String[] pieces=encoded.split("\\.",-1);
        if(pieces.length!=2)throw new GeneralSecurityException("Не удалось прочитать токен.");
        SecretKey key=(SecretKey)keystore().getKey(KEY,null);
        if(key==null)throw new GeneralSecurityException("Сохрани токен заново.");
        Cipher dec=Cipher.getInstance("AES/GCM/NoPadding");
        dec.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Base64.decode(pieces[0],Base64.NO_WRAP)));
        return new String(dec.doFinal(Base64.decode(pieces[1],Base64.NO_WRAP)),StandardCharsets.US_ASCII);
    }
    private static KeyStore keystore()throws GeneralSecurityException,IOException{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);return store;
    }
    Release lookup()throws Exception{
        String token=token();
        if(token.isEmpty())throw new IOException("Добавь токен чтения приватного репозитория.");
        HttpsURLConnection c=open(URI.create(API+"latest"),"application/vnd.github+json",token);
        try {
            int status=c.getResponseCode();
            if(status!=200)throw apiError(status);
            JSONObject json;
            try(InputStream in=c.getInputStream()){
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                copy(in,data,2*1024*1024,null);
                json=new JSONObject(data.toString("UTF-8"));
            }
            if(json.optBoolean("draft")||json.optBoolean("prerelease"))return null;
            String version=UpdatePolicy.version(json.getString("tag_name"));
            if(!UpdatePolicy.newer(version,installed().versionName))return null;
            JSONArray assets=json.getJSONArray("assets");
            for(int i=0;i<assets.length();i++){
                JSONObject a=assets.getJSONObject(i);
                if(!UpdatePolicy.apkName(version).equals(a.optString("name")))continue;
                long id=a.getLong("id"),size=a.getLong("size");
                String digest=a.optString("digest","");
                if(!digest.matches("sha256:[0-9A-Fa-f]{64}"))throw new IOException("Релиз не содержит SHA‑256 APK.");
                if(id>0&&size>0&&size<=APK_MAX)return new Release(version,digest.substring(7),id,size);
            }
            throw new IOException("В релизе нет подходящего APK.");
        }finally{c.disconnect();}
    }
    void download(Release release)throws Exception{
        synchronized(DOWNLOAD_LOCK){
            String token=token();
            if(token.isEmpty())throw new IOException("Для загрузки нужен токен чтения.");
            URI endpoint=URI.create(API+"assets/"+release.asset);
            File tmp=File.createTempFile("luno-download-", ".apk",ctx.getCacheDir());
            try {
                HttpsURLConnection c=open(endpoint,"application/octet-stream",token);
                try {
                    int s=c.getResponseCode();
                    if(s==302||s==301||s==303||s==307||s==308){
                        String target=c.getHeaderField("Location");c.disconnect();
                        URI dest=URI.create(target==null?"":target);
                        if(!UpdatePolicy.allowedAssetCdn(dest))throw new IOException("Неожиданный адрес загрузки GitHub.");
                        c=open(dest,"application/octet-stream","");
                        s=c.getResponseCode();
                    }
                    if(s!=200)throw apiError(s);
                    MessageDigest hash=MessageDigest.getInstance("SHA-256");
                    long actual;
                    try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(tmp)){
                        actual=copy(in,out,release.size,hash);
                    }
                    if(actual!=release.size||!release.digest.equalsIgnoreCase(hex(hash.digest())))
                        throw new IOException("Размер или SHA‑256 не совпадает.");
                }finally{c.disconnect();}
                if(!validUpgrade(tmp,release.version))throw new IOException("APK не прошёл проверку пакета, подписи или версии.");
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
        if(!f.isFile()||f.length()>APK_MAX)return false;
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
    private static HttpsURLConnection open(URI uri,String accept,String token)throws IOException{
        HttpsURLConnection c=(HttpsURLConnection)uri.toURL().openConnection();
        c.setConnectTimeout(6000);c.setReadTimeout(7000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept",accept);
        c.setRequestProperty("User-Agent","Remote-Luno-Android");
        if(!token.isEmpty()){
            c.setRequestProperty("Authorization","Bearer "+token);
            c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");
        }
        return c;
    }
    private static IOException apiError(int status){
        if(status==401||status==403||status==404)return new IOException("GitHub не дал доступ: проверь токен и разрешение Contents: read (HTTP "+status+").");
        return new IOException("Сервер обновлений не ответил успешно (HTTP "+status+").");
    }
    private static long copy(InputStream in,OutputStream out,long limit,MessageDigest digest)throws IOException{
        byte[] bytes=new byte[32768];long count=0;int n;long start=System.nanoTime();
        while((n=in.read(bytes))!=-1) {
            if(Thread.currentThread().isInterrupted()||System.nanoTime()-start>TimeUnit.SECONDS.toNanos(45))
                throw new InterruptedIOException("Загрузка прервана.");
            count+=n;if(count>limit)throw new IOException("Файл больше допустимого размера.");
            if(digest!=null)digest.update(bytes,0,n);
            out.write(bytes,0,n);
        }
        return count;
    }
    private static String hex(byte[] bytes){
        StringBuilder s=new StringBuilder();
        for(byte b:bytes){int v=b&255;s.append(Character.forDigit(v>>>4,16)).append(Character.forDigit(v&15,16));}
        return s.toString();
    }
}
