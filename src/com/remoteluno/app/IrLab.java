package com.remoteluno.app;

import java.io.*;
import java.util.*;

final class IrLab {
    static final int MAX_CHARS=524288, MAX_PULSES=2048, MAX_ENTRIES=64;
    static final class Trace {
        final String name;
        final int hz, total;
        final int[] samples;
        final String protocol, bytes;
        Trace(String name,int hz,int[] samples) {
            if(hz<20000||hz>100000||samples.length<3||samples.length>MAX_PULSES)throw new IllegalArgumentException("Частота или размер записи вне диапазона");
            long duration=0;
            for(int x:samples){if(x<1||x>500000)throw new IllegalArgumentException("Недопустимый импульс");duration+=x;}
            if(duration>3_000_000)throw new IllegalArgumentException("Запись дольше 3 секунд");
            this.name=name;this.hz=hz;this.samples=samples.clone();this.total=(int)duration;
            String[] decoded=decode(hz,this.samples);
            this.protocol=decoded[0];this.bytes=decoded[1];
        }
        String id(){return bytes.isEmpty()?"":protocol+"/"+bytes;}
        String csv(){
            StringBuilder out=new StringBuilder("frequency_hz,index,level,duration_us\n");
            for(int i=0;i<samples.length;i++)out.append(hz).append(',').append(i).append(',').append(i%2==0?"mark":"space").append(',').append(samples[i]).append('\n');
            return out.toString();
        }
    }
    static List<Trace> read(Reader reader) throws IOException {
        StringBuilder text=new StringBuilder();
        char[] chunk=new char[4096];int n;
        while((n=reader.read(chunk))!=-1) {
            if(text.length()+n>MAX_CHARS)throw new IOException("Файл больше допустимого размера");
            text.append(chunk,0,n);
        }
        String in=text.toString().replace("\ufeff","").trim();
        if(in.startsWith("frequency_hz,index,level,duration_us"))return Collections.singletonList(readCsv(in));
        if(!in.startsWith("Filetype: IR signals file"))throw new IOException("Выбери Flipper .ir или CSV из лаборатории");
        List<Trace> result=new ArrayList<>();
        Map<String,String> block=new HashMap<>();
        boolean version=false;
        for(String row:in.split("\\r?\\n")){
            row=row.trim();
            if(row.equals("Version: 1"))version=true;
            if(row.startsWith("#")||row.startsWith("name:")&&block.containsKey("name")){
                append(result,block);block.clear();
            }
            int split=row.indexOf(':');
            if(split>0){
                String k=row.substring(0,split).trim();
                if(Arrays.asList("name","type","frequency","data","protocol","address","command").contains(k))
                    block.put(k,row.substring(split+1).trim());
            }
        }
        append(result,block);
        if(!version||result.isEmpty())throw new IOException("Нет записей формата v1: RAW, NEC, Samsung32 или Sony SIRC");
        return result;
    }
    private static void append(List<Trace> result,Map<String,String> block) throws IOException {
        if(!block.containsKey("name"))return;
        if(result.size()>=MAX_ENTRIES)throw new IOException("Не больше 64 записей в одном файле");
        String label=block.get("name");
        if(label.length()>80)label=label.substring(0,80);
        try{
            if("raw".equals(block.get("type"))){
                String[] t=block.getOrDefault("data","").split("\\s+");
                if(t.length>MAX_PULSES)throw new IllegalArgumentException();
                int[] samples=new int[t.length];
                for(int i=0;i<t.length;i++)samples[i]=Integer.parseInt(t[i]);
                result.add(new Trace(label,Integer.parseInt(block.getOrDefault("frequency","")),samples));
            } else if("parsed".equals(block.get("type"))) {
                String proto=block.getOrDefault("protocol","");
                int addr, cmd;
                switch(proto){
                    case "NEC": case "SIRC": case "SIRC15": addr=1;cmd=1;break;
                    case "Samsung32": case "SIRC20": addr=2;cmd=1;break;
                    case "NECext": addr=2;cmd=2;break;
                    default:return;
                }
                String a=shortHex(block.get("address"),addr), c=shortHex(block.get("command"),cmd);
                IrSignal signal=IrSignal.decode(proto+":"+a+":"+c);
                result.add(new Trace(label,signal.frequency,signal.timings));
            }
        }catch(RuntimeException e){throw new IOException("Некорректная запись: "+label,e);}
    }
    private static String shortHex(String text,int count){
        if(text==null)throw new IllegalArgumentException();
        String[] parts=text.trim().split("\\s+");
        if(parts.length!=4)throw new IllegalArgumentException();
        StringBuilder out=new StringBuilder();
        for(int i=0;i<4;i++){
            if(!parts[i].matches("[0-9a-fA-F]{2}") || i>=count && !"00".equals(parts[i]))throw new IllegalArgumentException();
            if(i<count)out.append(parts[i]);
        }
        return out.toString();
    }
    private static Trace readCsv(String text)throws IOException {
        String[] rows=text.split("\\r?\\n");
        if(rows.length<4||rows.length>MAX_PULSES+1||!rows[0].equals("frequency_hz,index,level,duration_us"))
            throw new IOException("Некорректный заголовок или размер CSV");
        int[] p=new int[rows.length-1];int hz=0;
        try{
            for(int i=0;i<p.length;i++){
                String[] r=rows[i+1].split(",",-1);
                if(r.length!=4||Integer.parseInt(r[1])!=i||!(i%2==0?"mark":"space").equals(r[2]))throw new IllegalArgumentException();
                int f=Integer.parseInt(r[0]);if(i==0)hz=f;else if(hz!=f)throw new IllegalArgumentException();
                p[i]=Integer.parseInt(r[3]);
            }
            return new Trace("CSV",hz,p);
        }catch(IllegalArgumentException e){throw new IOException("Некорректные данные CSV",e);}
    }
    static String[] decode(int hz,int[] t) {
        if(hz>=34000&&hz<=42000&&t.length>=67&&near(t[1],4500)&&(near(t[0],9000)||near(t[0],4500))){
            int[] bytes=new int[4];
            boolean good=near(t[66],560);
            for(int i=0;i<32&&good;i++){
                if(!near(t[2+2*i],560))good=false;
                int gap=t[3+2*i];
                if(near(gap,1690))bytes[i/8]|=1<<(i%8);
                else if(!near(gap,560))good=false;
            }
            if(good&&(bytes[2]^bytes[3])==255)
                return new String[]{near(t[0],9000)?"NEC":"Samsung32",String.format(Locale.ROOT,"%02X %02X %02X %02X",bytes[0],bytes[1],bytes[2],bytes[3])};
        }
        if(hz>=36000&&hz<=44000&&t.length>=25&&near(t[0],2400)&&near(t[1],600)){
            int word=0,bits=0;
            for(int p=2;p<t.length && bits<=20;p+=2){
                if(near(t[p],1200))word|=1<<bits;
                else if(!near(t[p],600))break;
                bits++;
                if(p+1==t.length||t[p+1]>6500){
                    if(bits==12||bits==15||bits==20)
                        return new String[]{"Sony SIRC-"+bits,String.format(Locale.ROOT,"A=%X C=%02X",word>>>7,word&127)};
                    break;
                }
                if(!near(t[p+1],600))break;
            }
        }
        return new String[]{"RAW",""};
    }
    private static boolean near(int a,int b){return Math.abs(a-b)<=b/4;}
    static int similarity(Trace a,Trace b){
        int n=Math.min(a.samples.length,b.samples.length),ok=0;
        for(int i=0;i<n;i++){
            int x=a.samples[i],y=b.samples[i];
            if(Math.abs(x-y)<=Math.max(80,Math.max(x,y)/5))ok++;
        }
        return 100*ok/Math.max(a.samples.length,b.samples.length);
    }
    static Map<String,List<String>> matches(List<Catalog.Profile> profiles){
        Map<String,List<String>> index=new HashMap<>();
        for(Catalog.Profile p:profiles) {
            String[] keys={p.command,p.down,p.mute,p.up};
            String[] names={"питание","тише","без звука","громче"};
            for(int i=0;i<keys.length;i++){
                if(keys[i].isEmpty())continue;
                IrSignal signal=IrSignal.decode(keys[i]);
                String[] d=decode(signal.frequency,signal.timings);
                if(d[1].isEmpty())continue;
                List<String> found=index.computeIfAbsent(d[0]+"/"+d[1],k->new ArrayList<>());
                String candidate=p.title()+" · "+Catalog.categoryName(p.category)+" · "+names[i];
                if(!found.contains(candidate))found.add(candidate);
            }
        }
        return index;
    }
}
