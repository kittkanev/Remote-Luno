package com.remoteluno.app;

import java.io.File;
import java.io.IOException;
import org.json.*;

final class PublicUpdateTest {
    private static void check(boolean t){if(!t)throw new AssertionError();}
    private static void rejects(JsonWork work)throws Exception{
        try{work.run();throw new AssertionError("Expected IOException");}
        catch(IOException expected){}
    }
    private interface JsonWork {void run()throws Exception;}
    public static void main(String[] args)throws Exception{
        if(args.length==3 && "--live".equals(args[0])){
            PublicUpdate.Release latest=PublicUpdate.lookup(args[1]);
            check(latest!=null && "1.4.0".equals(latest.version));
            PublicUpdate.download(latest,new File(args[2]));
            check(PublicUpdate.lookup(latest.version)==null);
            System.out.println("OK: public lookup, anonymous download, size and digest, no update for "+latest.version);
            return;
        }
        String digest=new String(new char[64]).replace('\0','a');
        JSONObject asset=new JSONObject().put("name","Remote-Luno-1.4.0.apk")
            .put("browser_download_url",PublicUpdate.REPO+"/releases/download/v1.4.0/Remote-Luno-1.4.0.apk")
            .put("size",501).put("digest","sha256:"+digest);
        JSONObject fixture=new JSONObject().put("tag_name","v1.4.0").put("assets",new JSONArray().put(asset));
        PublicUpdate.Release r=PublicUpdate.parse(fixture.toString(),"1.3.3");
        check(r!=null && r.size==501 && r.version.equals("1.4.0"));
        PublicUpdate.verifyPayload(501,digest,r);
        rejects(()->PublicUpdate.verifyPayload(500,digest,r));
        rejects(()->PublicUpdate.verifyPayload(501,digest.replace('a','b'),r));
        check(PublicUpdate.parse(fixture.toString(),"1.4.0")==null);
        check(PublicUpdate.parse(fixture.toString(),"1.4.1")==null);
        fixture.put("prerelease",true);
        check(PublicUpdate.parse(fixture.toString(),"1.3.3")==null);
        fixture.put("prerelease",false);
        fixture.put("draft",true);
        check(PublicUpdate.parse(fixture.toString(),"1.3.3")==null);
        fixture.put("draft",false);
        asset.put("digest","sha256:bad");
        rejects(()->PublicUpdate.parse(fixture.toString(),"1.3.3"));
        asset.put("digest","sha256:"+digest);
        fixture.getJSONArray("assets").put(asset);
        rejects(()->PublicUpdate.parse(fixture.toString(),"1.3.3"));
        fixture.put("assets",new JSONArray().put(asset));
        asset.put("browser_download_url","https://example.net/Remote-Luno-1.4.0.apk");
        rejects(()->PublicUpdate.parse(fixture.toString(),"1.3.3"));
        System.out.println("OK: public feed: newer only, stable only, exact asset URL, duplicate/size/SHA rejection");
    }
}
