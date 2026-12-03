package com.remoteluno.app;

import org.json.*;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.concurrent.TimeUnit;

final class PublicUpdate {
    static final String REPO="https://github.com/kittkanev/Remote-Luno";
    static final String FEED="https://api.github.com/repos/kittkanev/Remote-Luno/releases/latest";
    static final long APK_MAX=20L*1024*1024;
    static final class Release {
        final String version,digest;
        final URI url;
        final long size;
        Release(String v,String d,URI u,long n){version=v;digest=d;url=u;size=n;}
    }
    static Release parse(String json,String installed)throws Exception{
        JSONObject obj=new JSONObject(json);
        if(obj.optBoolean("draft")||obj.optBoolean("prerelease"))return null;
        String version=UpdatePolicy.version(obj.getString("tag_name"));
        if(!UpdatePolicy.newer(version,installed))return null;
        JSONArray assets=obj.getJSONArray("assets");
        Release match=null;
        for(int i=0;i<assets.length();i++){
            JSONObject a=assets.getJSONObject(i);
            String filename=UpdatePolicy.apkName(version);
            if(!filename.equals(a.optString("name")))continue;
            String candidate=a.optString("browser_download_url"),digest=a.optString("digest");
            String expected=REPO+"/releases/download/v"+version+"/"+filename;
            long size=a.optLong("size",-1);
            if(!expected.equals(candidate)||!digest.matches("sha256:[0-9A-Fa-f]{64}")||
                size<=0||size>APK_MAX||match!=null)
                throw new IOException("Некорректный APK в релизе.");
            match=new Release(version,digest.substring(7),URI.create(candidate),size);
        }
        if(match==null)throw new IOException("В релизе нет подходящего APK.");
        return match;
    }
    static Release lookup(String installed)throws Exception{
        HttpsURLConnection c=open(URI.create(FEED),"application/vnd.github+json");
        try{
            int status=c.getResponseCode();
            if(status!=200)throw apiError(status);
            try(InputStream in=c.getInputStream()){
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                copy(in,data,2*1024*1024,null);
                return parse(data.toString("UTF-8"),installed);
            }
        }finally{c.disconnect();}
    }
    static void download(Release release,File output)throws Exception{
        URI expected=URI.create(REPO+"/releases/download/v"+release.version+"/"+UpdatePolicy.apkName(release.version));
        if(!expected.equals(release.url))throw new IOException("Неожиданный адрес APK.");
        URI target=release.url;
        for(int hops=0;hops<4;hops++){
            HttpsURLConnection c=open(target,"application/octet-stream");
            try{
                int status=c.getResponseCode();
                if(status==302||status==301||status==303||status==307||status==308){
                    String next=c.getHeaderField("Location");
                    URI dest=URI.create(next==null?"":next);
                    if(!UpdatePolicy.allowedAssetCdn(dest))throw new IOException("Неожиданный адрес загрузки GitHub.");
                    target=dest;continue;
                }
                if(status!=200)throw apiError(status);
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                long actual;
                try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(output)){
                    actual=copy(in,out,release.size,hash);
                }
                verifyPayload(actual,hex(hash.digest()),release);
                return;
            }finally{c.disconnect();}
        }
        throw new IOException("Слишком много перенаправлений.");
    }
    static void verifyPayload(long actual,String digest,Release release)throws IOException{
        if(actual!=release.size||!release.digest.equalsIgnoreCase(digest))
            throw new IOException("Размер или SHA-256 не совпадает.");
    }
    private static HttpsURLConnection open(URI uri,String accept)throws IOException{
        HttpsURLConnection c=(HttpsURLConnection)uri.toURL().openConnection();
        c.setConnectTimeout(6000);c.setReadTimeout(7000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept",accept);
        c.setRequestProperty("User-Agent","Remote-Luno-Android");
        return c;
    }
    private static IOException apiError(int status){
        if(status==429||status==403)return new IOException("GitHub ограничил запросы. Проверь позже (HTTP "+status+").");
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
