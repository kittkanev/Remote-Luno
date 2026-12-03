package com.remoteluno.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

public final class PhoneModelTest {
    private static void check(PhoneModel phone,String name,String code){
        if(!name.equals(phone.name)||!code.equals(phone.code))
            throw new AssertionError(phone.name+" / "+phone.code+" expected "+name+" / "+code);
    }
    private static PhoneModel real(String path,String brand,String maker,String device,String model)throws IOException{
        try(InputStream index=new FileInputStream(path)){
            return PhoneModel.identify(brand,maker,device,model,index);
        }
    }
    private static ByteArrayInputStream index(String rows)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(GZIPOutputStream out=new GZIPOutputStream(data)){
            out.write(("brand\tdevice\tmodel\tname\n"+rows).getBytes(StandardCharsets.UTF_8));
        }
        return new ByteArrayInputStream(data.toByteArray());
    }
    public static void main(String[] args)throws Exception{
        check(PhoneModel.identify("Xiaomi","2511FPC34G"),"POCO X8 Pro","2511FPC34G");
        check(PhoneModel.identify("unknown","unknown"),"Неизвестная модель","");
        check(PhoneModel.identify("Infinix","Infinix X6833B"),"Infinix X6833B","");
        String path=args[0];
        check(real(path,"POCO","Xiaomi","klee","2511FPC34G"),"POCO X8 Pro","2511FPC34G");
        check(real(path,"POCO","Xiaomi","marble","23049PCD8G"),"POCO F5","23049PCD8G");
        check(real(path,"samsung","samsung","e3q","SM-S928B"),"Galaxy S24 Ultra","SM-S928B");
        check(real(path,"Infinix","Infinix","Infinix-X6850","Infinix X6850"),"Infinix NOTE 40 Pro","Infinix X6850");
        check(real(path,"samsung","samsung","different","SM-S928B"),"samsung SM-S928B","");
        String ambiguous="Acme\ta\tSKU1\tPhone X\nAcme\tb\tSKU1\tPhone Y\n";
        check(PhoneModel.identify("Acme","Acme","a","SKU1",index(ambiguous)),"Phone X","SKU1");
        check(PhoneModel.identify("Acme","Acme","","SKU1",index(ambiguous)),"Acme SKU1","");
        check(PhoneModel.identify("Acme","Acme","z","SKU1",index(ambiguous)),"Acme SKU1","");
        check(PhoneModel.identify("Wrong","Wrong","a","SKU1",index(ambiguous)),"Wrong SKU1","");
        System.out.println("OK: offline real device catalog, unknown and ambiguous fallbacks");
    }
}
