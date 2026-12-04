package com.remoteluno.app;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.print.*;
import android.text.method.PasswordTransformationMethod;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.ConsumerIrManager;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static android.view.ViewGroup.LayoutParams.*;

public final class MainActivity extends Activity {
    private static final int BG=0xff0e0e11, SURFACE=0xff231b18, FG=0xfffff7ee,
        MUTED=0xffd0c3ba, ACCENT=0xffffbd91;
    private static final String[] CATEGORIES = {"", "Projector", "TVs", "Box", "A_V_receiver","DVD","Fan","Air_Purifiers"};
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private ConsumerIrManager ir;
    private List<Catalog.Profile> profiles=Collections.emptyList(), shown=Collections.emptyList();
    private final Map<String,Catalog.Profile> byKey=new HashMap<>();
    private final Set<String> favorites=new HashSet<>();
    private Catalog.Profile selected;
    private ProjectorCodes projectorCodes=ProjectorCodes.empty();
    private TextView projectorIrStatus;
    private SharedPreferences prefs;
    private LinearLayout root, actionPanel;
    private TextView profileName, mode, state, listTitle, star, help;
    private EditText search;
    private ListView list;
    private Spinner category;
    private boolean hasEmitter, sending, favoritesOnly;
    private long lastSend=-1, lastPower=-1;
    private static final int PICK_PRINT_FILE=701;
    private UpdateUi updates;
    private ExecutorService projectorWorker=Executors.newSingleThreadExecutor();
    private final List<TextView> powerButtons=new ArrayList<>();

    @Override public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        prefs=getSharedPreferences("controls",MODE_PRIVATE);
        if(!getPackageName().endsWith(".preview"))updates=new UpdateUi(this);
        favorites.addAll(prefs.getStringSet("favorites",Collections.emptySet()));
        if(bundle!=null) favoritesOnly=bundle.getBoolean("favorite",false);
        build();
        try {
            ir=getSystemService(ConsumerIrManager.class);
            hasEmitter=ir!=null && ir.hasIrEmitter();
        } catch (RuntimeException ignored) { hasEmitter=false; }
        state.setText(hasEmitter?"ИК-передатчик обнаружен":"ИК-передатчик недоступен. Просмотр каталога работает.");
        worker.execute(()->{
            try {
                List<Catalog.Profile> loaded=Catalog.load(new InputStreamReader(
                    getAssets().open("catalog.tsv"), StandardCharsets.UTF_8));
                ProjectorCodes supplementary=ProjectorCodes.empty();
                try{
                    supplementary=ProjectorCodes.load(new InputStreamReader(
                        getAssets().open("projector-controls.tsv"),StandardCharsets.UTF_8));
                }catch(IOException ignored){/* Keep the basic catalog available. */}
                final ProjectorCodes loadedProjectors=supplementary;
                runOnUiThread(()->{
                    if(isDestroyed()) return;
                    profiles=loaded;projectorCodes=loadedProjectors;
                    for(Catalog.Profile p:loaded) byKey.put(p.key,p);
                    selected=byKey.get(prefs.getString("profile",""));
                    renderSelection(); filter();
                });
            } catch(IOException e) {
                runOnUiThread(()->state.setText("Не удалось открыть встроенный каталог."));
            }
        });
    }
    private int dp(float v) { return Math.round(v*getResources().getDisplayMetrics().density); }
    private LinearLayout vertical() {
        LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;
    }
    private TextView text(String s,int sp,int color) {
        TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);return t;
    }
    private GradientDrawable shape(int color,int r) {
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(r));return d;
    }
    private TextView chip(String label,int color,int textColor) {
        TextView b=text(label,15,textColor);
        b.setGravity(Gravity.CENTER);b.setTypeface(null,Typeface.BOLD);
        b.setMinHeight(dp(48));b.setPadding(dp(13),dp(8),dp(13),dp(8));
        b.setBackground(Glass.ripple(dp(15),color==ACCENT));
        b.setFocusable(true);return b;
    }
    private void add(LinearLayout p,View v,int top) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        lp.topMargin=dp(top);p.addView(v,lp);
    }
    private void build() {
        root=vertical();
        root.setBackgroundColor(BG);
        root.setFocusableInTouchMode(true);
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(dp(16)+bars.left,dp(9)+bars.top,dp(16)+bars.right,dp(6)+bars.bottom);
            } else v.setPadding(dp(16),dp(9),dp(16),dp(6));
            return insets;
        });
        root.requestApplyInsets();
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);

        LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text("Remote Luno",26,FG); title.setTypeface(null,Typeface.BOLD);
        head.addView(title,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        help=chip("?",SURFACE,ACCENT);help.setContentDescription("Совместимость и помощь");
        help.setOnClickListener(v->showHelp());head.addView(help,new LinearLayout.LayoutParams(dp(48),WRAP_CONTENT));
        add(root,head,0);

        LinearLayout shortcuts=new LinearLayout(this);
        TextView projectors=chip("Проектор по Wi-Fi",SURFACE,ACCENT);
        LinearLayout.LayoutParams projectorsWidth=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);
        projectorsWidth.rightMargin=dp(6);
        shortcuts.addView(projectors,projectorsWidth);
        projectors.setOnClickListener(v->showNetworkProjector());
        TextView print=chip("Печать",SURFACE,ACCENT);
        shortcuts.addView(print,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        print.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Печать")
            .setItems(new String[]{"Принтеры в локальной сети","Системная печать Android"},(d,n)->{
                if(n==0)startActivity(new Intent(this,PrinterActivity.class));else pickPrint();
            }).show());
        LinearLayout.LayoutParams acWidth=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);
        acWidth.leftMargin=dp(6);
        TextView ac=chip("Кондиционеры",SURFACE,ACCENT);
        ac.setTextSize(13);ac.setPadding(dp(4),dp(8),dp(4),dp(8));
        ac.setOnClickListener(v->startActivity(new Intent(this,AcActivity.class)));
        shortcuts.addView(ac,acWidth);
        add(root,shortcuts,5);

        LinearLayout labRow=new LinearLayout(this);
        TextView lab=chip("Лаборатория ИК",SURFACE,ACCENT);
        LinearLayout.LayoutParams labWidth=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);
        labWidth.rightMargin=dp(6);
        labRow.addView(lab,labWidth);
        lab.setTextSize(13);lab.setPadding(dp(4),dp(8),dp(4),dp(8));
        lab.setOnClickListener(v->startActivity(new Intent(this,LabActivity.class)));
        TextView hardware=chip("Мой телефон",SURFACE,ACCENT);
        LinearLayout.LayoutParams hardwareWidth=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);
        hardwareWidth.rightMargin=dp(6);
        labRow.addView(hardware,hardwareWidth);
        hardware.setTextSize(13);hardware.setPadding(dp(4),dp(8),dp(4),dp(8));
        hardware.setOnClickListener(v->showHardware());
        TextView update=chip("Обновления",SURFACE,ACCENT);
        update.setTextSize(13);update.setPadding(dp(4),dp(8),dp(4),dp(8));
        if(updates!=null){
            labRow.addView(update,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
            update.setOnClickListener(v->updates.show());
        }
        add(root,labRow,5);

        LinearLayout card=vertical();card.setPadding(dp(14),dp(9),dp(14),dp(11));card.setBackground(shape(SURFACE,20));
        LinearLayout selection=new LinearLayout(this);selection.setGravity(Gravity.CENTER_VERTICAL);
        profileName=text("Выбери модель",20,FG);profileName.setTypeface(null,Typeface.BOLD);
        selection.addView(profileName,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        star=chip("☆",BG,ACCENT);star.setContentDescription("Добавить в избранное");
        star.setOnClickListener(v->toggleFavorite());selection.addView(star,new LinearLayout.LayoutParams(dp(49),WRAP_CONTENT));
        add(card,selection,0);
        mode=text("Команда отправляется только по нажатию.",13,MUTED);add(card,mode,1);
        actionPanel=vertical();add(card,actionPanel,8);
        state=text("Проверяю ИК-передатчик…",13,MUTED);state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(card,state,5);add(root,card,7);
        search=new EditText(this);search.setTextColor(FG);search.setHintTextColor(MUTED);
        search.setTextSize(15);search.setSingleLine(true);search.setHint("Поиск по марке или модели");
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        search.setPadding(dp(12),0,dp(10),0);search.setMinHeight(dp(48));search.setBackground(shape(SURFACE,13));
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int c,int f){}
            public void onTextChanged(CharSequence s,int a,int b,int c){filter();}
            public void afterTextChanged(Editable e){}
        });
        add(root,search,9);
        LinearLayout filters=new LinearLayout(this);filters.setGravity(Gravity.CENTER_VERTICAL);
        category=new Spinner(this,Spinner.MODE_DROPDOWN);
        String[] labels=new String[CATEGORIES.length];labels[0]="Вся техника";
        for(int i=1;i<labels.length;i++) labels[i]=Catalog.categoryName(CATEGORIES[i]);
        ArrayAdapter<String> types=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,labels);
        types.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        category.setAdapter(types);category.setContentDescription("Категория техники");
        filters.addView(category,new LinearLayout.LayoutParams(0,dp(48),1));
        TextView favoritesFilter=chip(favoritesOnly?"★ Избранное":"☆ Избранное",SURFACE,ACCENT);
        favoritesFilter.setOnClickListener(v->{
            favoritesOnly=!favoritesOnly;
            favoritesFilter.setText(favoritesOnly?"★ Избранное":"☆ Избранное");
            filter();
        });
        filters.addView(favoritesFilter);add(root,filters,4);
        listTitle=text("Загружаю каталог…",13,MUTED);add(root,listTitle,1);
        list=new ListView(this);list.setDividerHeight(dp(1));
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int i){return shown.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View recycled,ViewGroup parent){
                Catalog.Profile p=shown.get(i);
                TextView row=recycled instanceof TextView?(TextView)recycled:text("",15,FG);
                row.setText((favorites.contains(p.key)?"★ ":"")+p.title()+"\n"+Catalog.categoryName(p.category));
                row.setPadding(dp(10),dp(8),dp(8),dp(8));row.setMinHeight(dp(53));
                row.setBackgroundColor(selected==p?0xff3d261c:BG);
                return row;
            }
        });
        list.setOnItemClickListener((parent,view,pos,id)->{
            selected=shown.get(pos);
            prefs.edit().putString("profile",selected.key).apply();
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(),0);
            search.clearFocus();
            state.setText(hasEmitter?"Готово к отправке. Наведи торец телефона на приёмник.":"ИК-передатчик недоступен.");
            renderSelection(); ((BaseAdapter)list.getAdapter()).notifyDataSetChanged();
        });
        root.addView(list,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        category.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){filter();}
            public void onNothingSelected(AdapterView<?> p){filter();}
        });
        renderSelection();
    }
    private void filter() {
        if(list==null || category==null || search==null) return;
        String cat=CATEGORIES[Math.max(0,category.getSelectedItemPosition())];
        String[] words=search.getText().toString().toLowerCase(Locale.ROOT).trim().split("\\s+");
        List<Catalog.Profile> result=new ArrayList<>();
        outer:for(Catalog.Profile p:profiles) {
            if(!cat.isEmpty()&&!cat.equals(p.category) || favoritesOnly&&!favorites.contains(p.key)) continue;
            for(String w:words) if(!p.search.contains(w)) continue outer;
            result.add(p);
        }
        shown=result;
        ((BaseAdapter)list.getAdapter()).notifyDataSetChanged();
        listTitle.setText(profiles.isEmpty()?"Загружаю каталог…":shown.isEmpty()?"Ничего не найдено":"Профилей: "+shown.size());
    }
    private void renderSelection() {
        if(actionPanel==null) return;
        profileName.setText(selected==null?"Выбери модель":selected.title());
        boolean favorite=selected!=null && favorites.contains(selected.key);
        star.setText(favorite?"★":"☆");
        star.setContentDescription(favorite?"Убрать из избранного":"Добавить в избранное");
        star.setEnabled(selected!=null);
        star.setAlpha(selected==null?0.45f:1f);
        boolean discrete=selected!=null && selected.key.equals("manual-1");
        List<ProjectorCodes.Command> extra=selected==null?Collections.emptyList():projectorCodes.forProfile(selected.key);
        mode.setText(selected==null?"Выбор профиля не отправляет команду.":
            !extra.isEmpty()?"ИК-пульт проектора · кнопки зависят от модели":
            discrete?"Отдельные команды питания · InFocus IN5148HD":
            Catalog.categoryName(selected.category)+" · одна кнопка, как на пульте");
        actionPanel.removeAllViews(); powerButtons.clear();
        if(discrete){
            LinearLayout pair=new LinearLayout(this);
            TextView on=makePower("Включить","NECext:874e:3ac5"),off=makePower("Выключить","NECext:874e:39c6");
            LinearLayout.LayoutParams a=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);a.rightMargin=dp(6);
            pair.addView(on,a);pair.addView(off,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));add(actionPanel,pair,0);
        }
        add(actionPanel,makePower("Питание · вкл / выкл",selected==null?null:selected.command),discrete?6:0);
        if(selected!=null && (!selected.down.isEmpty()||!selected.mute.isEmpty()||!selected.up.isEmpty())){
            LinearLayout sound=new LinearLayout(this);
            sound.addView(volume("Тише",selected.down),new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
            sound.addView(volume("Без звука",selected.mute),new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
            sound.addView(volume("Громче",selected.up),new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
            add(actionPanel,sound,5);
        }
        if(!extra.isEmpty()){
            TextView more=chip("Меню и кнопки проектора",SURFACE,ACCENT);
            more.setOnClickListener(v->showProjectorIr(extra));add(actionPanel,more,6);
        }
        refreshButtons();
    }

    private void showProjectorIr(List<ProjectorCodes.Command> commands){
        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=vertical();
        panel.setPadding(dp(14),dp(4),dp(14),dp(10));scroll.addView(panel);
        TextView feedback=text(hasEmitter?"Направь ИК-передатчик телефона на проектор.":
            "ИК-передатчик недоступен. Кнопки доступны только для просмотра.",14,MUTED);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        projectorIrStatus=feedback;add(panel,feedback,0);
        Map<String,ProjectorCodes.Command> remaining=new LinkedHashMap<>();
        for(ProjectorCodes.Command command:commands)
            if(!selected.key.equals("manual-1")||!command.isPower())remaining.put(command.id,command);
        List<TextView> dialogButtons=new ArrayList<>();
        String[][] groups={{"menu","up","exit"},{"left","ok","right"},{"back","down","source"}};
        for(String[] group:groups){
            LinearLayout row=new LinearLayout(this);
            boolean populated=false;
            for(String key:group){
                ProjectorCodes.Command c=remaining.remove(key);
                View cell;
                if(c!=null){cell=projectorButton(c,dialogButtons);populated=true;}
                else cell=new Space(this);
                LinearLayout.LayoutParams width=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);
                width.rightMargin=dp(3);row.addView(cell,width);
            }
            if(populated)add(panel,row,4);
        }
        for(ProjectorCodes.Command command:remaining.values())add(panel,projectorButton(command,dialogButtons),4);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(selected.title()).setView(scroll)
            .setNegativeButton("Закрыть",null).create();
        dialog.setOnDismissListener(d->{powerButtons.removeAll(dialogButtons);projectorIrStatus=null;});
        dialog.show();refreshButtons();
    }
    private TextView projectorButton(ProjectorCodes.Command command,List<TextView> buttons){
        TextView key=chip(command.label,SURFACE,ACCENT);
        key.setTextSize(13);key.setPadding(dp(4),dp(6),dp(4),dp(6));
        key.setOnClickListener(v->send(command.payload,command.isPower()));
        buttons.add(key);powerButtons.add(key);return key;
    }

    private TextView volume(String label,String payload){
        TextView b=chip(label,BG,ACCENT);
        if(payload.isEmpty()){b.setEnabled(false);b.setAlpha(.38f);b.setContentDescription(label+": нет команды для этого профиля");}
        else {b.setOnClickListener(v->send(payload,false));powerButtons.add(b);}
        return b;
    }
    private TextView makePower(String label,String payload){
        TextView button=chip(label,ACCENT,FG);
        button.setOnClickListener(v->send(payload,true));
        powerButtons.add(button);return button;
    }
    private void refreshButtons() {
        boolean enabled=selected!=null && hasEmitter && !sending;
        for(TextView b:powerButtons) {b.setEnabled(enabled);b.setAlpha(enabled?1f:0.43f);}
    }
    private void toggleFavorite() {
        if(selected==null) return;
        if(!favorites.add(selected.key)) favorites.remove(selected.key);
        prefs.edit().putStringSet("favorites",new HashSet<>(favorites)).apply();
        renderSelection();filter();
    }
    private void send(String payload,boolean power) {
        if(payload==null || !hasEmitter || selected==null || sending) return;
        long now=SystemClock.elapsedRealtime();
        if(lastSend>=0 && now-lastSend<180 || power && lastPower>=0 && now-lastPower<800)return;
        if(power) lastPower=now;
        lastSend=now;sending=true;refreshButtons();
        String target=selected.title();
        worker.execute(()->{
            String message;
            try {
                IrSignal signal=IrSignal.decode(payload);
                ConsumerIrManager.CarrierFrequencyRange[] ranges=ir.getCarrierFrequencies();
                boolean supported=ranges==null || ranges.length==0;
                if(ranges!=null) for(ConsumerIrManager.CarrierFrequencyRange r:ranges)
                    supported|=signal.frequency>=r.getMinFrequency() && signal.frequency<=r.getMaxFrequency();
                if(!supported) message="Телефон не поддерживает частоту этого профиля.";
                else {
                    ir.transmit(signal.frequency,signal.timings);
                    message="ИК-команда отправлена: "+target+". Устройство не подтверждает приём.";
                }
            } catch(RuntimeException e) {
                message="Не удалось отправить ИК-команду. Проверь поддержку телефона и профиль.";
            }
            final String result=message;
            runOnUiThread(()->{if(!isDestroyed()){state.setText(result);if(projectorIrStatus!=null)projectorIrStatus.setText(result);sending=false;refreshButtons();}});
        });
    }
    private void pickPrint(){
        try{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","image/*"});
            startActivityForResult(i,PICK_PRINT_FILE);
        }catch(ActivityNotFoundException e){Toast.makeText(this,"Нет системного выбора файлов.",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=PICK_PRINT_FILE || resultCode!=RESULT_OK || data==null)return;
        Uri uri=data.getData();
        if(uri==null||!"content".equals(uri.getScheme()))return;
        try{
            String mime=getContentResolver().getType(uri);
            boolean photo=mime!=null&&mime.startsWith("image/");
            if(!photo&&!"application/pdf".equals(mime))throw new IllegalArgumentException();
            PrintManager pm=getSystemService(PrintManager.class);
            if(pm==null)throw new IllegalStateException();
            pm.print("Remote Luno",new PrintFiles(this,uri,photo),null);
        }catch(RuntimeException e){new AlertDialog.Builder(this).setMessage("Не удалось открыть печать. Выбери PDF или изображение и проверь службу печати Android.").setPositiveButton("ОК",null).show();}
    }
    private void showNetworkProjector(){
        LinearLayout panel=vertical();
        panel.setPadding(dp(18),0,dp(18),dp(10));
        ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        TextView guide=text("Одна локальная сеть, PJLink включён в меню проектора. Введи IP из его сетевых настроек.",14,MUTED);add(panel,guide,3);
        EditText ip=new EditText(this);
        ip.setSingleLine(true);ip.setHint("IP проектора · 192.168.1.50");ip.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        ip.setText(prefs.getString("projector-ip",""));add(panel,ip,5);
        EditText pass=new EditText(this);
        pass.setSingleLine(true);pass.setHint("Пароль PJLink, если задан");
        pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setTransformationMethod(PasswordTransformationMethod.getInstance());pass.setSaveEnabled(false);
        add(panel,pass,5);
        TextView result=text("«Статус» проверяет соединение, не меняя питание.",14,MUTED);
        result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(panel,result,7);
        ArrayList<TextView> commands=new ArrayList<>();
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Проектор по сети")
            .setView(scroll).setNegativeButton("Закрыть",null).create();
        addNetworkRow(panel,commands,ip,pass,result,dlg,new String[]{"Статус","Включить","Выключить"},
            new PjLink.Action[]{PjLink.Action.STATUS,PjLink.Action.ON,PjLink.Action.OFF});
        addNetworkRow(panel,commands,ip,pass,result,dlg,new String[]{"Тише","Громче"},
            new PjLink.Action[]{PjLink.Action.VOLUME_DOWN,PjLink.Action.VOLUME_UP});
        addNetworkRow(panel,commands,ip,pass,result,dlg,new String[]{"Отключить звук","Вернуть звук"},
            new PjLink.Action[]{PjLink.Action.MUTE,PjLink.Action.UNMUTE});
        addNetworkRow(panel,commands,ip,pass,result,dlg,new String[]{"Узнать производителя и модель"},
            new PjLink.Action[]{PjLink.Action.MANUFACTURER});
        TextView info=text("Громкость ± доступна на поддерживаемых моделях PJLink Class 2. Для включения нужен активный LAN в режиме ожидания. Меню и стрелки доступны через ИК-пульт, если они есть в выбранном профиле.",13,MUTED);
        add(panel,info,8);
        dlg.show();
        dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dlg.setOnDismissListener(d->pass.setText(""));
    }
    private void addNetworkRow(LinearLayout panel,ArrayList<TextView> commands,EditText ip,EditText pass,
            TextView result,AlertDialog dlg,String[] titles,PjLink.Action[] actions){
        LinearLayout row=new LinearLayout(this);
        for(int i=0;i<titles.length;i++){
            TextView b=chip(titles[i],SURFACE,ACCENT);
            b.setTextSize(13); b.setPadding(dp(4),dp(6),dp(4),dp(6));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);
            if(i+1<titles.length)lp.rightMargin=dp(4);
            row.addView(b,lp);commands.add(b);
            PjLink.Action action=actions[i];
            b.setOnClickListener(v->{
                String address=ip.getText().toString().trim();
                try{PjLink.privateIp(address);}catch(IllegalArgumentException e){ip.setError(e.getMessage());return;}
                ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(ip.getWindowToken(),0);
                String password=pass.getText().toString();
                if(action==PjLink.Action.OFF){
                    new AlertDialog.Builder(this).setTitle("Выключить проектор?")
                        .setMessage(address).setNegativeButton("Отмена",null)
                        .setPositiveButton("Выключить",(d,n)->sendPj(address,password,action,commands,result,dlg)).show();
                } else sendPj(address,password,action,commands,result,dlg);
            });
        }
        add(panel,row,5);
    }
    private void sendPj(String ip,String password,PjLink.Action action,ArrayList<TextView> commands,TextView status,AlertDialog dlg){
        for(TextView b:commands){b.setEnabled(false);b.setAlpha(.45f);}
        status.setText("Подключаюсь к "+ip+"…");
        projectorWorker.execute(()->{
            String feedback;
            boolean ok=false;
            try {
                String first=PjLink.control(ip,password,action);
                if(action==PjLink.Action.MANUFACTURER){
                    try{feedback=first+" · "+PjLink.control(ip,password,PjLink.Action.MODEL);}
                    catch(IOException e){feedback="Производитель: "+first+". Модель не получена.";}
                } else feedback=first;
                ok=true;
            }
            catch(java.net.SocketTimeoutException e){feedback="Проектор не ответил. Проверь IP, сеть и настройки PJLink.";}
            catch(java.net.ConnectException e){feedback="Не удалось подключиться. Проверь PJLink и доступ к сети.";}
            catch(IOException|RuntimeException e){feedback=e.getMessage()==null?"Ошибка подключения.":e.getMessage();}
            final String message=feedback;
            final boolean saved=ok;
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(saved)prefs.edit().putString("projector-ip",ip).apply();
                if(!dlg.isShowing())return;
                status.setText(message);
                for(TextView b:commands){b.setEnabled(true);b.setAlpha(1f);}
            });
        });
    }
    private void showHardware(){
        PhoneModel preliminary=PhoneModel.identify(Build.MANUFACTURER,Build.MODEL);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Совместимость телефона")
            .setMessage(hardwareDetails(preliminary)).setPositiveButton("ОК",null).show();
        worker.execute(()->{
            try(InputStream catalog=getAssets().open("phone-models.tsv.gz")){
                PhoneModel resolved=PhoneModel.identify(Build.BRAND,Build.MANUFACTURER,Build.DEVICE,Build.MODEL,catalog);
                runOnUiThread(()->{
                    if(!isDestroyed()&&dialog.isShowing())dialog.setMessage(hardwareDetails(resolved));
                });
            }catch(IOException ignored){}
        });
    }
    private String hardwareDetails(PhoneModel device){
        String message=device.name+" · Android "+Build.VERSION.RELEASE+
            (device.code.isEmpty()?"":"\nКод модели: "+device.code)+"\n\n";
        if(hasEmitter){
            message+="Системный ИК-передатчик доступен.";
            try{
                ConsumerIrManager.CarrierFrequencyRange[] ranges=ir.getCarrierFrequencies();
                if(ranges!=null) for(ConsumerIrManager.CarrierFrequencyRange r:ranges)
                    message+="\n"+r.getMinFrequency()+"–"+r.getMaxFrequency()+" Гц";
            }catch(RuntimeException ignored){}
        }else message+="Прошивка не предоставила приложению ИК-передатчик. Лаборатория, печать и PJLink доступны без него.";
        return message+"\n\nОтправка ИК не получает ответа от техники. Модель проектора можно запросить по PJLink.";
    }
    private void showHelp() {
        new AlertDialog.Builder(this).setTitle("Как пользоваться")
            .setMessage("Найди точную модель или номер пульта. Наведи торец телефона на ИК-приёмник и нажми питание. Выбор профиля, поиск и избранное не передают сигнал.\n\n"
            +"Если проектор просит подтверждение выключения, нажми ещё раз только после появления запроса.\n\n"
            +"Профили «Пульт …» — варианты из открытой базы, а не названия моделей. Найденный профиль не гарантирует совместимость. Мониторы без ИК-приёмника и техника с пультом только Bluetooth не поддерживаются.")
            .setPositiveButton("Понятно",null).show();
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putBoolean("favorite",favoritesOnly);}
    @Override protected void onResume(){super.onResume();if(updates!=null)updates.start();}
    @Override protected void onPause(){if(updates!=null)updates.stop();super.onPause();}
    @Override protected void onDestroy(){if(updates!=null)updates.close();worker.shutdownNow();projectorWorker.shutdownNow();super.onDestroy();}
}
