package com.remoteluno.app;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.widget.*;
import java.util.concurrent.TimeUnit;

final class UpdateUi {
    private static final long INTERVAL=TimeUnit.HOURS.toMillis(6), RETRY=TimeUnit.MINUTES.toMillis(15);
    private final Activity host;
    private final UpdateClient client;
    private final java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private boolean busy,foreground,registered,ready;
    private String status="Готово к проверке обновлений.";
    private PublicUpdate.Release release;
    private TextView statusView;
    private AlertDialog panel;
    private final Runnable timer=()->automatic();
    private final ConnectivityManager.NetworkCallback network=new ConnectivityManager.NetworkCallback(){
        @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities caps){
            if(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                ui.post(()->{if(foreground)automatic();});
        }
    };
    UpdateUi(Activity host){
        this.host=host;client=new UpdateClient(host);
    }
    void start(){
        foreground=true;
        ConnectivityManager cm=host.getSystemService(ConnectivityManager.class);
        if(!registered&&cm!=null)try{cm.registerDefaultNetworkCallback(network);registered=true;}catch(RuntimeException ignored){}
        automatic();
    }
    void stop(){
        foreground=false;ui.removeCallbacks(timer);
        ConnectivityManager cm=host.getSystemService(ConnectivityManager.class);
        if(registered&&cm!=null)try{cm.unregisterNetworkCallback(network);}catch(RuntimeException ignored){}
        registered=false;
    }
    void close(){stop();worker.shutdownNow();}
    private void automatic(){
        ui.removeCallbacks(timer);
        if(!foreground)return;
        if(!client.settings.getBoolean("auto",true))return;
        long now=System.currentTimeMillis();
        long retry=client.settings.getLong("retry-at",0)-now;
        if(retry>0&&retry<=RETRY){ui.postDelayed(timer,retry);return;}
        long age=now-client.settings.getLong("last",0);
        if(age<0||age>=INTERVAL) {
            ConnectivityManager cm=host.getSystemService(ConnectivityManager.class);
            Network n=cm==null?null:cm.getActiveNetwork();
            NetworkCapabilities caps=n==null?null:cm.getNetworkCapabilities(n);
            if(caps!=null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) check(true);
            ui.postDelayed(timer,INTERVAL);
        } else ui.postDelayed(timer,INTERVAL-age);
    }
    void show(){
        LinearLayout stack=new LinearLayout(host);stack.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(18*host.getResources().getDisplayMetrics().density);stack.setPadding(p,0,p,p);
        ScrollView scroll=new ScrollView(host);scroll.addView(stack);
        TextView instructions=new TextView(host);
        instructions.setText("Проверка и скачивание из GitHub работают без аккаунта и токена. Автопроверка запускается, пока приложение открыто. Установку нужно подтвердить в Android.");
        stack.addView(instructions);
        statusView=new TextView(host);statusView.setPadding(0,p/2,0,p/2);stack.addView(statusView);
        Switch auto=new Switch(host);auto.setText("Автопроверка и скачивание при интернете");auto.setPadding(0,p/2,0,p/2);
        auto.setChecked(client.settings.getBoolean("auto",true));
        auto.setOnCheckedChangeListener((b,on)->{
            client.settings.edit().putBoolean("auto",on).remove("last").remove("retry-at").apply();
            if(on)automatic();else ui.removeCallbacks(timer);
        });
        stack.addView(auto);
        button(stack,"Проверить сейчас",()->check(false));
        button(stack,"Скачать найденное обновление",()->fetch());
        button(stack,"Установить скачанный APK",()->install());
        button(stack,"Открыть релизы GitHub",()->{
            try{host.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(UpdateClient.RELEASES)));}
            catch(ActivityNotFoundException e){setStatus("Браузер недоступен.");}
        });
        panel=new AlertDialog.Builder(host).setTitle("Обновления").setView(scroll).setNegativeButton("Закрыть",null).create();
        panel.show();
        setStatus(ready?"APK готов. Нажми «Установить скачанный APK».":status);
    }
    private void button(LinearLayout parent,String title,Runnable run){
        Button b=new Button(host);b.setAllCaps(false);b.setText(title);Glass.button(b);b.setOnClickListener(v->run.run());parent.addView(b);
    }
    private void check(boolean auto){
        if(busy)return;
        busy=true;
        if(!auto)setStatus("Проверяю GitHub…");
        worker.execute(()->{
            String message;PublicUpdate.Release latest=null;boolean installed=false; boolean success=false;
            try {
                latest=client.lookup();
                if(latest==null)message="Обновлений нет.";
                else if(auto && client.settings.getBoolean("auto",true)){
                    client.download(latest);installed=true;
                    message="Remote Luno "+latest.version+" скачан. Подтверди установку в разделе «Обновления».";
                }else message="Есть версия "+latest.version+". Нажми «Скачать найденное обновление».";
                success=true;
            }catch(Exception e){
                message=publicError(e);
            }
            if(success){
                android.content.SharedPreferences.Editor flags=client.settings.edit().remove("retry-at");
                if(latest==null||installed)flags.putLong("last",System.currentTimeMillis());
                else flags.remove("last");
                flags.apply();
            }else client.settings.edit().putLong("retry-at",System.currentTimeMillis()+RETRY).apply();
            final boolean downloaded=installed;
            final String feedback=message;
            final PublicUpdate.Release result=latest;
            ui.post(()->{
                if(host.isDestroyed())return;
                busy=false;release=result;if(downloaded)ready=true;
                if(!auto||downloaded||result!=null)setStatus(feedback);
                if(foreground)automatic();
                if(downloaded&&foreground)Toast.makeText(host,feedback,Toast.LENGTH_LONG).show();
            });
        });
    }
    private void fetch(){
        if(busy)return;
        if(release==null){setStatus("Сначала проверь наличие новой версии.");return;}
        PublicUpdate.Release target=release;
        busy=true;setStatus("Скачиваю и проверяю APK…");
        worker.execute(()->{
            boolean ok=false;String message;
            try{client.download(target);ok=true;message="APK готов. Нажми «Установить скачанный APK».";}
            catch(Exception e){message=publicError(e);}
            final boolean done=ok;final String notice=message;
            ui.post(()->{if(!host.isDestroyed()){busy=false;ready=done||ready;setStatus(notice);}});
        });
    }
    private void install(){
        if(busy)return;
        busy=true;
        worker.execute(()->{
            final boolean valid=client.ready();
            ui.post(()->{
                if(host.isDestroyed())return;
                busy=false;ready=valid;
                if(!valid){setStatus("Нет проверенного APK новее установленной версии.");return;}
                try{
                    if(!host.getPackageManager().canRequestPackageInstalls()){
                        setStatus("Разреши установку для Remote Luno, затем снова нажми «Установить скачанный APK».");
                        host.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:"+host.getPackageName())));
                        return;
                    }
                    Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateFiles.uri(host),UpdateFiles.MIME)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    host.startActivity(i);
                }catch(RuntimeException e){setStatus("Не удалось открыть установщик Android. APK есть в GitHub Releases.");}
            });
        });
    }
    private String publicError(Exception e){
        // Never show HTTP headers, signed redirect URLs, or key material.
        if(e instanceof java.net.SocketTimeoutException || e instanceof java.net.UnknownHostException)
            return "GitHub недоступен. Проверь интернет.";
        String m=e.getMessage();
        if(e instanceof java.io.IOException && m!=null &&
            (m.startsWith("GitHub ограничил")||m.startsWith("Сервер обновлений не ответил")||
             m.startsWith("В релизе нет")||m.startsWith("Релиз не содержит")||
             m.startsWith("APK не прошёл")||m.startsWith("Размер или SHA")))return m;
        return "Не удалось проверить или скачать обновление. Проверь интернет.";
    }
    private void setStatus(String text){status=text;if(statusView!=null)statusView.setText(text);}
}
