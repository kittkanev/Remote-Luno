package com.remoteluno.app;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Ipp {
    static final int GET=0x000b, PRINT=0x0002, MAX_REPLY=256*1024;
    static final long MAX_DOCUMENT=25L*1024*1024;
    static final String[] ATTR={"printer-state","printer-state-reasons","printer-is-accepting-jobs",
        "printer-make-and-model","document-format-supported","job-creation-attributes-supported",
        "copies-supported","media-supported","sides-supported","print-color-mode-supported","page-ranges-supported"};
    static final class Endpoint {
        final URL url; final String uri;
        Endpoint(InetAddress host,int port,String path,boolean tls) throws IOException {
            byte[] raw=host.getAddress();
            boolean ula=raw.length==16&&(raw[0]&254)==252;
            if (!(host.isSiteLocalAddress()||ula) || host.isLoopbackAddress() ||
                port<1 || port>65535 || path==null || path.length()>250 ||
                !path.matches("/?[A-Za-z0-9._~/-]+") || path.startsWith("//") ||
                Arrays.asList(path.split("/")).contains(".."))
                throw new IOException("Недопустимый локальный адрес принтера");
            try {
                String address=host.getHostAddress();
                if(address.indexOf('%')>=0)throw new IOException("Адрес с зоной не поддерживается");
                String resource=path.startsWith("/")?path:"/"+path;
                url=new URI(tls?"https":"http",null,address,port,resource,null,null).toURL();
                uri=new URI(tls?"ipps":"ipp",null,address,port,resource,null,null).toASCIIString();
            } catch(URISyntaxException e){throw new IOException("Неверный адрес IPP",e);}
        }
    }
    static final class Value {
        final int type; final byte[] data;
        Value(int t,byte[] d){type=t;data=d;}
        String text(){return new String(data,StandardCharsets.UTF_8);}
        int number(int offset){return java.nio.ByteBuffer.wrap(data,offset,4).getInt();}
    }
    static final class Reply {
        final int code;
        final Map<String,List<Value>> values=new HashMap<>();
        Reply(int c){code=c;}
        List<Value> get(String k){return values.getOrDefault(k,Collections.emptyList());}
        List<String> options(String k){
            List<String> a=new ArrayList<>();
            for(Value v:get(k))if((v.type==0x44||v.type==0x49)&&v.data.length<160 &&
                v.text().matches("[A-Za-z0-9._+/-]+")&&!a.contains(v.text()))a.add(v.text());
            return a;
        }
        int integer(String k,int fallback) {
            for(Value v:get(k))if((v.type==0x21||v.type==0x23)&&v.data.length==4)return v.number(0);
            return fallback;
        }
        boolean flag(String k,boolean fallback) {
            for(Value v:get(k))if(v.type==0x22&&v.data.length==1)return v.data[0]==1;
            return fallback;
        }
        int copies(){
            if(!options("job-creation-attributes-supported").contains("copies"))return 1;
            for(Value v:get("copies-supported"))if(v.type==0x33&&v.data.length==8&&v.number(0)<=1)
                return Math.max(1,Math.min(99,v.number(4)));
            return 1;
        }
        boolean supported(String attribute){
            return options("job-creation-attributes-supported").contains(attribute);
        }
        String status(){
            switch(integer("printer-state",0)){
            case 3: return "Готов";
            case 4: return "Печатает";
            case 5: return "Остановлен";
            default: return "В сети, состояние не указано";
            }
        }
        String reasons(){
            List<String> notes=new ArrayList<>();
            for(String why:options("printer-state-reasons")){
                if(why.equals("none"))continue;
                if(why.startsWith("media-empty")||why.startsWith("media-needed"))why="Нет бумаги";
                else if(why.startsWith("media-jam"))why="Замятие бумаги";
                else if(why.startsWith("toner-low"))why="Мало тонера";
                else if(why.startsWith("toner-empty"))why="Нет тонера";
                else if(why.startsWith("door-open"))why="Открыта крышка";
                if(!notes.contains(why)&&notes.size()<6)notes.add(why);
            }
            return String.join(", ",notes);
        }
    }
    private static void attr(DataOutputStream out,int tag,String key,byte[] value)throws IOException{
        byte[] name=key.getBytes(StandardCharsets.US_ASCII);
        out.writeByte(tag);out.writeShort(name.length);out.write(name);
        out.writeShort(value.length);out.write(value);
    }
    private static void attr(DataOutputStream out,int tag,String key,String value)throws IOException{
        attr(out,tag,key,value.getBytes(StandardCharsets.UTF_8));
    }
    static boolean validPages(String s){
        if(!s.matches("[1-9][0-9]{0,5}-[1-9][0-9]{0,5}"))return false;
        String[] parts=s.split("-");
        return Integer.parseInt(parts[0])<=Integer.parseInt(parts[1]);
    }
    static byte[] request(int op,String uri,int id,String mime,int copies,Map<String,String> opts)
            throws IOException {
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(data);
        out.writeByte(2);out.writeByte(0);out.writeShort(op);out.writeInt(id);out.writeByte(1);
        attr(out,0x47,"attributes-charset","utf-8");
        attr(out,0x48,"attributes-natural-language","en");
        attr(out,0x45,"printer-uri",uri);
        if(op==GET){
            for(int i=0;i<ATTR.length;i++)attr(out,0x44,i==0?"requested-attributes":"",ATTR[i]);
        } else if(op==PRINT){
            attr(out,0x42,"job-name","Remote Luno");
            attr(out,0x49,"document-format",mime);
            attr(out,0x22,"ipp-attribute-fidelity",new byte[]{1});
            if(copies>1||!opts.isEmpty()){
                out.writeByte(2);
                if(copies>1)attr(out,0x21,"copies",java.nio.ByteBuffer.allocate(4).putInt(copies).array());
                for(String k:Arrays.asList("media","sides","print-color-mode"))
                    if(opts.containsKey(k))attr(out,0x44,k,opts.get(k));
                String range=opts.get("page-ranges");
                if(range!=null){
                    if(!validPages(range))throw new IOException("Неверный диапазон страниц");
                    String[] parts=range.split("-");
                    attr(out,0x33,"page-ranges",java.nio.ByteBuffer.allocate(8)
                        .putInt(Integer.parseInt(parts[0])).putInt(Integer.parseInt(parts[1])).array());
                }
            }
        } else throw new IOException("Unsupported IPP operation");
        out.writeByte(3);
        return data.toByteArray();
    }
    static Reply parse(byte[] packet,int id)throws IOException{
        if(packet.length<9||packet.length>MAX_REPLY)throw new IOException("Неверный ответ IPP");
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(packet));
        int version=in.readUnsignedByte();in.readUnsignedByte();
        Reply reply=new Reply(in.readUnsignedShort());
        if((version!=1&&version!=2)||in.readInt()!=id)throw new IOException("Неверная сессия IPP");
        String name=null;int group=0;
        for(int i=0;i<4096;i++){
            int tag=in.readUnsignedByte();
            if(tag==3)return reply;
            if(tag<0x10){name=null;group=tag;continue;}
            if(tag==0x7f||group==0)throw new IOException("Неподдерживаемый тип IPP");
            int len=in.readUnsignedShort();
            if(len>255)throw new IOException("Некорректное имя IPP");
            if(len>0){
                byte[] key=new byte[len];in.readFully(key);
                name=new String(key,StandardCharsets.US_ASCII);
            }
            int valueLen=in.readUnsignedShort();
            if(valueLen>in.available())throw new EOFException("Неполный ответ IPP");
            byte[] value=new byte[valueLen];in.readFully(value);
            if(name==null)throw new IOException("Значение IPP без имени");
            if((group==4&&Arrays.asList(ATTR).contains(name))||(group==2&&name.equals("job-id"))){
                List<Value> entries=reply.values.computeIfAbsent(name,k->new ArrayList<>());
                if(entries.size()<256)entries.add(new Value(tag,value));
            }
        }
        throw new IOException("Слишком много атрибутов IPP");
    }
    static Reply query(Endpoint ep)throws IOException{return exchange(ep,GET,null,null,1,Collections.emptyMap());}
    static Reply submit(Endpoint ep,File file,String mime,int copies,Map<String,String> options)throws IOException{
        if(file==null||file.length()<1||file.length()>MAX_DOCUMENT||
            !(mime.equals("application/pdf")||mime.equals("image/jpeg"))||copies<1||copies>99)
            throw new IOException("Неподдерживаемый файл или параметры");
        return exchange(ep,PRINT,file,mime,copies,options);
    }
    private static Reply exchange(Endpoint ep,int op,File file,String mime,int copies,Map<String,String> opts)
            throws IOException{
        int id=new java.security.SecureRandom().nextInt(Integer.MAX_VALUE-1)+1;
        byte[] payload=request(op,ep.uri,id,mime,copies,opts);
        HttpURLConnection conn=(HttpURLConnection)ep.url.openConnection(Proxy.NO_PROXY);
        try{
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(2500);conn.setReadTimeout(6000);
            conn.setRequestMethod("POST");conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type","application/ipp");
            conn.setRequestProperty("Accept","application/ipp");
            conn.setFixedLengthStreamingMode(payload.length+(file==null?0:file.length()));
            try(OutputStream out=conn.getOutputStream()){
                out.write(payload);
                if(file!=null)try(InputStream src=new FileInputStream(file)){
                    byte[] buf=new byte[32768];for(int n;(n=src.read(buf))!=-1;)out.write(buf,0,n);
                }
            }
            int status=conn.getResponseCode();
            if(status!=200)throw new IOException("HTTP "+status);
            String type=conn.getContentType();
            if(type==null||!type.split(";",2)[0].trim().equalsIgnoreCase("application/ipp"))
                throw new IOException("Устройство вернуло не IPP");
            try(InputStream in=conn.getInputStream()){
                ByteArrayOutputStream body=new ByteArrayOutputStream();
                byte[] buf=new byte[4096];
                for(int n;(n=in.read(buf))!=-1;){
                    if(body.size()+n>MAX_REPLY)throw new IOException("Слишком длинный ответ");
                    body.write(buf,0,n);
                }
                Reply reply=parse(body.toByteArray(),id);
                if(reply.code>0xff)throw new IOException("Ошибка IPP: "+Integer.toHexString(reply.code));
                return reply;
            }
        } finally {conn.disconnect();}
    }
}
