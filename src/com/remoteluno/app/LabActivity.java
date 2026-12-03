package com.remoteluno.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public final class LabActivity extends Activity {
    private static final int IMPORT=91,EXPORT=92;
    private static final int BG=0xff0e0e11, CARD=0xff231b18, INK=0xfffff7ee, BLUE=0xffffae75;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private IrLab.Trace current,anchor;
    private TextView status, details, candidates;
    private Wave wave;
    private Map<String,List<String>> matchIndex;
    private String pendingCsv;

    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);body.setBackgroundColor(BG);
        body.setPadding(dp(16),dp(10),dp(16),dp(14));
        body.setOnApplyWindowInsetsListener((v,inset)->{
            if(Build.VERSION.SDK_INT>=30){
                Insets i=inset.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(dp(16)+i.left,dp(10)+i.top,dp(16)+i.right,dp(14)+i.bottom);
            }
            return inset;
        });
        scroll.addView(body);setContentView(scroll);
        button(body,"‹  К пульту",v->finish());
        show(body,"Лаборатория ИК",27,INK);
        show(body,"Запиши кнопку на внешнем ИК-приёмнике и импортируй её. Телефон сам запись не снимает. Файлы анализируются локально и не передаются на технику.",14,0xffd0c3ba);
        button(body,"Открыть файл .ir или CSV",v->pick());
        button(body,"Открыть пример InFocus",v->{
            IrSignal data=IrSignal.decode("NECext:874e:17e8");
            select(new IrLab.Trace("Пример · InFocus · питание",data.frequency,data.timings));
        });
        status=show(body,"Нет записи",15,BLUE);
        details=show(body,"",14,INK);
        details.setTextIsSelectable(true);
        wave=new Wave();body.addView(wave,new LinearLayout.LayoutParams(-1,dp(133)));
        button(body,"Сделать текущую запись эталоном A",v->{
            if(current==null){notice("Сначала открой запись.");return;}
            anchor=current;render();
        });
        button(body,"Убрать эталон A",v->{anchor=null;render();});
        button(body,"Сохранить текущие импульсы в CSV",v->export());
        show(body,"Марки и модели из каталога",19,INK);
        candidates=show(body,"Сначала открой запись.",14,0xffd0c3ba);
        candidates.setTextIsSelectable(true);
        render();
        io.execute(()->{
            try(InputStream in=getAssets().open("catalog.tsv")){
                Map<String,List<String>> built=IrLab.matches(Catalog.load(new InputStreamReader(in,StandardCharsets.UTF_8)));
                runOnUiThread(()->{if(!isDestroyed()){matchIndex=built;render();}});
            }catch(IOException|RuntimeException e){
                runOnUiThread(()->{if(!isDestroyed())candidates.setText("Каталог сопоставления недоступен.");});
            }
        });
    }
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private TextView show(LinearLayout parent,String label,int size,int color){
        TextView t=new TextView(this);t.setTextColor(color);t.setTextSize(size);t.setText(label);
        t.setPadding(0,dp(6),0,dp(6));parent.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;
    }
    private void button(LinearLayout parent,String label,View.OnClickListener click){
        Button b=new Button(this);b.setAllCaps(false);b.setText(label);Glass.button(b);b.setOnClickListener(click);
        parent.addView(b,new LinearLayout.LayoutParams(-1,-2));
    }
    private void pick(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        // File managers give .ir files different MIME types. The parser validates contents.
        i.setType("*/*");try{startActivityForResult(i,IMPORT);}
        catch(ActivityNotFoundException e){notice("Нет системного выбора файлов.");}
    }
    private void export(){
        if(current==null){notice("Сначала открой запись.");return;}
        pendingCsv=current.csv();
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/csv");i.putExtra(Intent.EXTRA_TITLE,"remote-luno-ir.csv");
        try{startActivityForResult(i,EXPORT);}catch(ActivityNotFoundException e){pendingCsv=null;notice("Нет системного сохранения файлов.");}
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putString("export",pendingCsv);
    }
    @Override protected void onRestoreInstanceState(Bundle state){
        super.onRestoreInstanceState(state);pendingCsv=state.getString("export");
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || data==null) {if(request==EXPORT)pendingCsv=null;return;}
        Uri uri=data.getData();
        if(uri==null||!"content".equals(uri.getScheme()))return;
        if(request==IMPORT){
            status.setText("Читаю запись…");
            io.execute(()->{
                try(InputStream stream=getContentResolver().openInputStream(uri)){
                    if(stream==null)throw new IOException("Файл недоступен");
                    List<IrLab.Trace> traces=IrLab.read(new InputStreamReader(stream,StandardCharsets.UTF_8));
                    runOnUiThread(()->{
                        if(isDestroyed())return;
                        if(traces.size()==1){select(traces.get(0));return;}
                        String[] labels=new String[traces.size()];
                        for(int i=0;i<labels.length;i++)labels[i]=traces.get(i).name+" · "+traces.get(i).protocol;
                        render();
                        new AlertDialog.Builder(this).setTitle("Выбери запись").setItems(labels,(d,which)->select(traces.get(which))).setNegativeButton("Отмена",null).show();
                    });
                }catch(IOException|RuntimeException e){
                    runOnUiThread(()->{if(!isDestroyed()){render();new AlertDialog.Builder(this).setTitle("Не удалось открыть файл").setMessage(e.getMessage()).setPositiveButton("ОК",null).show();}});
                }
            });
        } else if(request==EXPORT && pendingCsv!=null){
            final String content=pendingCsv;pendingCsv=null;
            io.execute(()->{
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException();
                    out.write(content.getBytes(StandardCharsets.UTF_8));
                    runOnUiThread(()->{if(!isDestroyed())notice("CSV сохранён.");});
                }catch(IOException|RuntimeException e){runOnUiThread(()->{if(!isDestroyed())notice("Не удалось сохранить CSV.");});}
            });
        }
    }
    private void select(IrLab.Trace trace){current=trace;render();}
    private void render(){
        wave.invalidate();
        if(current==null){
            status.setText("Нет записи");details.setText("");candidates.setText("Сначала открой запись.");return;
        }
        status.setText(current.name+" · "+current.protocol);
        String s=String.format(Locale.ROOT,"%.1f кГц · %d импульсов/пауз · %.1f мс",current.hz/1000f,current.samples.length,current.total/1000f);
        if(!current.bytes.isEmpty())s+="\nКоманда: "+current.bytes;
        else s+="\nПротокол не распознан; исходные импульсы сохранены.";
        if(anchor!=null)s+="\nA: "+anchor.name+" · "+IrLab.similarity(anchor,current)+"% импульсов совпали по длительности\n"
            +(!current.id().isEmpty()&&current.id().equals(anchor.id())?"Декодированная команда совпадает.":"Совпадение декодированной команды не подтверждено.");
        details.setText(s);
        if(current.id().isEmpty()){candidates.setText("Нет декодированной команды для точного поиска.");return;}
        if(matchIndex==null){candidates.setText("Загружаю каталог сопоставления…");return;}
        List<String> list=matchIndex.getOrDefault(current.id(),Collections.emptyList());
        if(list.isEmpty()){candidates.setText("Этой команды в каталоге нет.");return;}
        StringBuilder text=new StringBuilder("Совпадения в каталоге: "+list.size()+". Это кандидаты; общий код не подтверждает модель.\n");
        for(int i=0;i<Math.min(16,list.size());i++)text.append("\n• ").append(list.get(i));
        if(list.size()>16)text.append("\n\nПоказаны первые 16.");
        candidates.setText(text);
    }
    private void notice(String t){Toast.makeText(this,t,Toast.LENGTH_SHORT).show();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    private final class Wave extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Wave(){super(LabActivity.this);setContentDescription("Осциллограмма сигнала; длительности доступны в CSV.");}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            p.setColor(CARD);p.setStyle(Paint.Style.FILL);
            c.drawRoundRect(0,0,getWidth(),getHeight(),dp(12),dp(12),p);
            if(current==null)return;
            int window=Math.min(110000,Math.max(current.total,anchor==null?0:anchor.total));
            float start=dp(10), width=getWidth()-start*2;
            if(width<=0)return;
            if(anchor!=null)trace(c,anchor,start,width,dp(74),0xff71eadf,window);
            trace(c,current,start,width,dp(31),BLUE,window);
            p.setStyle(Paint.Style.FILL);p.setColor(INK);p.setTextSize(dp(11));
            c.drawText((anchor==null?"Сигнал":"A бирюзовый · текущий сиреневый")+"   0–"+(window/1000)+" мс",start,getHeight()-dp(9),p);
        }
        private void trace(Canvas c,IrLab.Trace trace,float x,float width,float y,int color,int window){
            Path path=new Path();path.moveTo(x,y);
            int elapsed=0;
            for(int i=0;i<trace.samples.length&&elapsed<window;i++){
                float h=i%2==0?y-dp(15):y;
                path.lineTo(x+width*elapsed/window,h);
                elapsed+=trace.samples[i];
                path.lineTo(x+width*Math.min(elapsed,window)/window,h);
            }
            p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1.5f));
            c.drawPath(path,p);
        }
    }
}
