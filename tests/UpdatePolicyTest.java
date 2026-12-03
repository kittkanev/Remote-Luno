package com.remoteluno.app;
import java.net.URI;
final class UpdatePolicyTest {
    static void check(boolean v){if(!v)throw new AssertionError();}
    public static void main(String[] args){
        check(UpdatePolicy.newer("v1.10.0","1.2.3"));
        check(!UpdatePolicy.newer("v1.2.0","1.2.0"));
        check(!UpdatePolicy.newer("1.2.0","1.2.1"));
        check("Remote-Luno-1.2.0.apk".equals(UpdatePolicy.apkName("v1.2.0")));
        check(UpdatePolicy.allowedAssetCdn(URI.create("https://release-assets.githubusercontent.com/a?token=x")));
        for(String bad:new String[]{"http://release-assets.githubusercontent.com/a","https://release-assets.githubusercontent.com.example.org/a","https://example.net@release-assets.githubusercontent.com/a","https://release-assets.githubusercontent.com:8080/a","https://release-assets.githubusercontent.com/a#fragment"})
            check(!UpdatePolicy.allowedAssetCdn(URI.create(bad)));
        for(String bad:new String[]{"v1.2.0-beta","01.2.3","v1.2","v1.2.3/../"}) {
            try{UpdatePolicy.version(bad);throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        System.out.println("OK: update version monotonicity and GitHub CDN redirect restrictions");
    }
}
