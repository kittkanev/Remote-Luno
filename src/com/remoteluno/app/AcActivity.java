package com.remoteluno.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.hardware.ConsumerIrManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public final class AcActivity extends Activity {
    private static final int BG=0xff0e0e11, FG=0xfffff7ee, MUTED=0xffd0c3ba, ACCENT=0xffffbd91;
    private static final String[] FIELDS={"Режим","Вентилятор","Температура","Жалюзи"};
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout root;
    private ConsumerIrManager ir;
    private boolean hasEmitter, sending;
    private long lastSend=-1;
    private int screen;
    private List<AcCatalog.Profile> profiles=Collections.emptyList(), shown=Collections.emptyList();
    private AcCatalog.Profile selected;
    private AcCatalog.Remote remote;
    private AcCatalog.Setting pending;
    private TextView status, apply, off;
    private String currentQuery="";

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        if(saved!=null)currentQuery=saved.getString("query","");
        try{ir=getSystemService(ConsumerIrManager.class);hasEmitter=ir!=null&&ir.hasIrEmitter();}
        catch(RuntimeException ignored){hasEmitter=false;}
        root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFocusableInTouchMode(true);
        root.setPadding(dp(16),dp(10),dp(16),dp(8));
        if(Build.VERSION.SDK_INT>=30) root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            root.setPadding(dp(16)+bars.left,dp(10)+bars.top,dp(16)+bars.right,dp(8)+bars.bottom);
            return insets;
        });
        setContentView(root);root.requestApplyInsets();
        header("Кондиционеры",false);
        add(root,label("Загружаю офлайн-каталог…",15,MUTED),12);
        String restore=saved==null?null:saved.getString("profile");
        worker.execute(()->{
            try {
                List<AcCatalog.Profile> data=AcCatalog.readIndex(new InputStreamReader(
                    getAssets().open("ac-index.tsv"),StandardCharsets.UTF_8));
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    profiles=data;showCatalog();
                    if(restore!=null)for(AcCatalog.Profile p:profiles)if(p.id.equals(restore)){select(p);break;}
                });
            } catch(IOException e){
                runOnUiThread(()->{if(!isDestroyed()){header("Кондиционеры",false);
                    add(root,label("Не удалось открыть каталог кондиционеров.",15,MUTED),12);}});
            }
        });
    }

    private void showCatalog(){
        screen++;
        selected=null;remote=null;pending=null;status=null;apply=null;off=null;
        header("Кондиционеры",false);
        String last=getPreferences(MODE_PRIVATE).getString("last-ac","");
        for(AcCatalog.Profile p:profiles)if(p.id.equals(last)){
            TextView quick=button("Последний: "+p.title(),false);
            quick.setOnClickListener(v->select(p));add(root,quick,8);break;
        }
        EditText search=new EditText(this);
        search.setTextColor(FG);search.setHintTextColor(MUTED);search.setSingleLine(true);
        search.setHint("Марка, модель или код пульта");search.setText(currentQuery);
        add(root,search,6);
        TextView count=label("",13,MUTED);add(root,count,5);
        ListView list=new ListView(this);
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int i){return shown.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View recycled,ViewGroup parent){
                AcCatalog.Profile p=shown.get(i);
                TextView view=recycled instanceof TextView?(TextView)recycled:label("",16,FG);
                view.setText(p.title()+(p.trial?"\nПробный профиль":""));
                view.setPadding(dp(8),dp(10),dp(8),dp(10));view.setMinHeight(dp(50));
                return view;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent,view,pos,id)->select(shown.get(pos)));
        root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        Runnable filter=()->{
            List<AcCatalog.Profile> hits=new ArrayList<>();
            for(AcCatalog.Profile row:profiles)if(row.matches(currentQuery))hits.add(row);
            shown=hits;adapter.notifyDataSetChanged();
            count.setText(hits.isEmpty()?"Ничего не найдено. Проверь маркировку пульта.":"Профилей: "+hits.size());
        };
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int c,int f){}
            public void onTextChanged(CharSequence s,int a,int b,int c){currentQuery=s.toString();filter.run();}
            public void afterTextChanged(Editable e){}
        });
        filter.run();
    }

    private void select(AcCatalog.Profile profile){
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(root.getWindowToken(),0);
        selected=profile;
        remote=null;pending=null;status=null;apply=null;off=null;
        int target=++screen;
        header(profile.title(),true);
        add(root,label("Открываю профиль…",15,MUTED),10);
        worker.execute(()->{
            try {
                AcCatalog.Remote data=AcCatalog.readRemote(getAssets().open("ac.lunoac"),profile);
                runOnUiThread(()->{
                    if(isDestroyed()||screen!=target)return;
                    remote=data;pending=data.initial();
                    getPreferences(MODE_PRIVATE).edit().putString("last-ac",profile.id).apply();
                    renderRemote(null);
                });
            } catch(IOException e){
                runOnUiThread(()->{if(!isDestroyed()&&screen==target){header(profile.title(),true);
                    add(root,label("Не удалось открыть ИК-профиль.",15,MUTED),10);}});
            }
        });
    }

    private void renderRemote(String retainedStatus){
        header(selected.title(),true);
        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(panel);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        String intro=selected.trial?
            "Сверь код на пульте. Совместимость с твоим кондиционером не проверена. Направь телефон на блок и проверь отклик.":
            "Направь ИК-передатчик телефона на внутренний блок. Настройки отправятся только после нажатия кнопки.";
        add(panel,label(intro,14,MUTED),8);
        for(int field=0;field<FIELDS.length;field++){
            final int f=field;
            List<String> options=remote.options(pending,field);
            if(field==3&&options.size()==1&&options.get(0).equals("-"))continue;
            String value=pending.value(f);
            TextView control=button(FIELDS[f]+" · "+display(f,value),false);
            control.setEnabled(options.size()>1);control.setAlpha(options.size()>1?1f:.67f);
            control.setOnClickListener(v->{
                String[] choices=new String[options.size()];
                for(int i=0;i<choices.length;i++)choices[i]=display(f,options.get(i));
                new AlertDialog.Builder(this).setTitle(FIELDS[f])
                    .setSingleChoiceItems(choices,options.indexOf(pending.value(f)),(dialog,which)->{
                        pending=remote.choose(pending,f,options.get(which));
                        dialog.dismiss();renderRemote(null);
                    }).setNegativeButton("Отмена",null).show();
            });
            add(panel,control,8);
        }
        apply=button("Включить / применить",true);off=button("Выключить",false);
        apply.setOnClickListener(v->send(remote.on,pending.signal));off.setOnClickListener(v->send("",remote.off));
        add(panel,apply,16);add(panel,off,8);
        status=label(retainedStatus!=null?retainedStatus:hasEmitter?
            "Состояние кондиционера не считывается.":"В телефоне нет доступного ИК-передатчика.",14,MUTED);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(panel,status,10);
        updateButtons();
    }

    private void send(String preamble,String payload){
        if(!hasEmitter||sending)return;
        long now=SystemClock.elapsedRealtime();
        if(lastSend>=0&&now-lastSend<500)return;
        lastSend=now;sending=true;updateButtons();
        int target=screen;
        worker.execute(()->{
            String result;
            try {
                IrSignal signal=IrSignal.decode(payload);
                IrSignal start=preamble.isEmpty()?null:IrSignal.decode(preamble);
                if(!supports(signal.frequency)||start!=null&&!supports(start.frequency))
                    result="Телефон не поддерживает частоту этого профиля.";
                else{
                    if(start!=null){ir.transmit(start.frequency,start.timings);Thread.sleep(500);}
                    ir.transmit(signal.frequency,signal.timings);
                    result="Команда отправлена. Проверь отклик кондиционера.";
                }
            }catch(InterruptedException e){Thread.currentThread().interrupt();result="Отправка прервана.";}
            catch(RuntimeException e){result="Не удалось отправить ИК-команду.";}
            final String message=result;
            runOnUiThread(()->{
                if(isDestroyed())return;
                sending=false;
                if(target==screen&&status!=null)status.setText(message);
                updateButtons();
            });
        });
    }

    private boolean supports(int frequency){
        ConsumerIrManager.CarrierFrequencyRange[] ranges=ir.getCarrierFrequencies();
        if(ranges==null||ranges.length==0)return true;
        for(ConsumerIrManager.CarrierFrequencyRange range:ranges)
            if(frequency>=range.getMinFrequency()&&frequency<=range.getMaxFrequency())return true;
        return false;
    }

    private void updateButtons(){
        boolean enabled=hasEmitter&&!sending;
        if(apply!=null){apply.setEnabled(enabled);apply.setAlpha(enabled?1f:.45f);}
        if(off!=null){off.setEnabled(enabled);off.setAlpha(enabled?1f:.45f);}
    }

    private void header(String text,boolean within){
        root.removeAllViews();
        LinearLayout row=new LinearLayout(this);
        TextView back=button("‹",false);back.setContentDescription(within?"К списку кондиционеров":"Назад");
        back.setOnClickListener(v->{if(within)showCatalog();else finish();});
        row.addView(back,new LinearLayout.LayoutParams(dp(49),-2));
        TextView title=label(text,20,FG);title.setPadding(dp(10),dp(5),0,dp(5));
        title.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        add(root,row,1);
    }
    private void add(LinearLayout box,View view,int top){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);box.addView(view,p);
    }
    private int dp(int px){return Math.round(px*getResources().getDisplayMetrics().density);}
    private TextView label(String text,int sp,int color){
        TextView v=new TextView(this);v.setText(text);v.setTextColor(color);v.setTextSize(sp);return v;
    }
    private TextView button(String text,boolean accent){
        TextView v=label(text,15,accent?FG:ACCENT);v.setGravity(android.view.Gravity.CENTER);
        v.setMinHeight(dp(48));v.setPadding(dp(10),dp(8),dp(10),dp(8));v.setFocusable(true);
        v.setBackground(Glass.ripple(dp(15),accent));return v;
    }
    private static String display(int field,String value){
        if(field==2){
            int n=Integer.parseInt(value);
            return (n%10==0?Integer.toString(n/10):String.format(Locale.ROOT,"%.1f",n/10.0))+" °C";
        }
        switch(value){
            case "auto":return "Авто";case "cool":return "Охлаждение";case "heat":return "Обогрев";
            case "dry":return "Осушение";case "fan":return "Вентиляция";case "low":return "Низкая";
            case "mid":return "Средняя";case "high":return "Высокая";case "silence":case "quiet":return "Тихая";
            case "turbo":return "Турбо";case "on":case "swing":return "Качание";
            case "stop_swing":case "off":return "Без качания";case "-":return "Не задано";
            default:return value.replace('_',' ');
        }
    }

    @Override public void onBackPressed(){if(selected!=null)showCatalog();else super.onBackPressed();}
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putString("query",currentQuery);
        if(selected!=null)out.putString("profile",selected.id);
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
