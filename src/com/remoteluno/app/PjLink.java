package com.remoteluno.app;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;

final class PjLink {
    enum Action {
        MANUFACTURER("INF1","?"), MODEL("INF2","?"), STATUS("POWR","?"), ON("POWR","1"), OFF("POWR","0"),
        MUTE("AVMT","21"), UNMUTE("AVMT","20"),
        VOLUME_UP("SVOL","1",2), VOLUME_DOWN("SVOL","0",2);
        final String name, value;
        final int cls;
        Action(String name,String value){this(name,value,1);}
        Action(String name,String value,int cls){this.name=name;this.value=value;this.cls=cls;}
        String prefix(){return "%"+cls+name;}
    }
    static byte[] privateIp(String ip) {
        String[] parts=ip.trim().split("\\.",-1);
        byte[] address=new byte[4];
        if(parts.length!=4) throw new IllegalArgumentException("Четыре числа IPv4, без порта.");
        for(int i=0;i<4;i++){
            if(!parts[i].matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(parts[i])>255)
                throw new IllegalArgumentException("Некорректный IPv4.");
            address[i]=(byte)Integer.parseInt(parts[i]);
        }
        int a=address[0]&255, b=address[1]&255, d=address[3]&255;
        if(!(a==10 || a==172&&b>=16&&b<=31 || a==192&&b==168) || d==0 || d==255)
            throw new IllegalArgumentException("Нужен локальный IPv4 проектора, например 192.168.1.50.");
        return address;
    }
    static String control(String ip,String password,Action action) throws IOException {
        InetAddress addr=InetAddress.getByAddress(privateIp(ip));
        try(Socket s=new Socket()){
            s.connect(new InetSocketAddress(addr,4352),1800);
            s.setSoTimeout(2000);
            return exchange(s.getInputStream(),s.getOutputStream(),password,action);
        }
    }
    static String exchange(InputStream in,OutputStream out,String password,Action action) throws IOException {
        String greeting=line(in);
        String auth="";
        if(greeting.equals("PJLINK 0")) {}
        else if(greeting.matches("PJLINK 1 [0-9A-Fa-f]{8}")) {
            if(password.isEmpty()) throw new IOException("Проектор требует пароль PJLink.");
            if(!password.matches("[ -~]{1,128}")) throw new IOException("Пароль PJLink должен содержать только символы ASCII.");
            auth=md5(greeting.substring(9)+password);
        } else if(greeting.startsWith("PJLINK 2")) {
            throw new IOException("Этот проектор требует новый режим аутентификации PJLink; он пока не поддерживается.");
        } else throw new IOException("Устройство не ответило как проектор PJLink.");
        out.write((auth+action.prefix()+" "+action.value+"\r").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        String response=line(in);
        if(response.equals("PJLINK ERRA")) throw new IOException("Пароль PJLink отклонён.");
        String expected=action.prefix()+"=";
        if(!response.startsWith(expected)) throw new IOException("Проектор вернул неожиданный ответ.");
        String body=response.substring(expected.length());
        if((action==Action.MANUFACTURER||action==Action.MODEL)&&!body.isEmpty()&&!body.matches("ERR[1-4]"))return body;
        switch(body){
            case "OK": return "Проектор принял команду.";
            case "0": if(action==Action.STATUS) return "Проектор в режиме ожидания."; break;
            case "1": if(action==Action.STATUS) return "Проектор включён."; break;
            case "2": if(action==Action.STATUS) return "Проектор остывает."; break;
            case "3": if(action==Action.STATUS) return "Проектор прогревается."; break;
            case "ERR1": throw new IOException("Проектор не поддерживает эту команду.");
            case "ERR2": throw new IOException("Проектор не принял параметр команды.");
            case "ERR3": throw new IOException("Команда временно недоступна на проекторе.");
            case "ERR4": throw new IOException("Проектор сообщил об ошибке.");
        }
        throw new IOException("Не удалось подтвердить команду.");
    }
    private static String line(InputStream in) throws IOException {
        StringBuilder text=new StringBuilder();
        long stop=System.nanoTime()+2_000_000_000L;
        while(text.length()<192 && System.nanoTime()<stop){
            int c=in.read();
            if(c==13)return text.toString();
            if(c<32 || c>126)break;
            text.append((char)c);
        }
        throw new IOException("Неполный ответ PJLink.");
    }
    static String md5(String input) throws IOException {
        try {
            byte[] digest=MessageDigest.getInstance("MD5").digest(input.getBytes(StandardCharsets.US_ASCII));
            StringBuilder hex=new StringBuilder(32);
            for(byte b:digest){int x=b&255;hex.append(Character.forDigit(x>>>4,16)).append(Character.forDigit(x&15,16));}
            return hex.toString();
        } catch(NoSuchAlgorithmException e){throw new IOException("Аутентификация PJLink недоступна.",e);}
    }
}
