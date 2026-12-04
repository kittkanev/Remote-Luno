package com.remoteluno.app;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ProjectorCodesTest {
    private static void require(boolean condition, String reason) {
        if(!condition) throw new AssertionError(reason);
    }

    private static void expectPayload(ProjectorCodes codes, String key, String id, String payload) {
        for(ProjectorCodes.Command command:codes.forProfile(key)) {
            if(command.id.equals(id)) {
                require(command.payload.equals(payload),"Wrong frame for "+key+"/"+id);
                return;
            }
        }
        throw new AssertionError("Missing "+key+"/"+id);
    }

    public static void main(String[] args) throws Exception {
        List<Catalog.Profile> base=Catalog.load(new InputStreamReader(
            Files.newInputStream(Paths.get(args[0])),StandardCharsets.UTF_8));
        ProjectorCodes enhanced=ProjectorCodes.load(new InputStreamReader(
            Files.newInputStream(Paths.get(args[1])),StandardCharsets.UTF_8));
        Map<String,Catalog.Profile> canonical=new HashMap<>();
        Set<String> brandsWithMenu=new HashSet<>();
        int profiles=0,commands=0,menus=0;
        for(Catalog.Profile profile:base) {
            canonical.put(profile.key,profile);
            List<ProjectorCodes.Command> list=enhanced.forProfile(profile.key);
            if(list.isEmpty()) continue;
            require(profile.category.equals("Projector"),"Non-projector profile gained commands");
            profiles++;
            for(ProjectorCodes.Command command:list) {
                IrSignal signal=IrSignal.decode(command.payload);
                require(signal.timings.length>=3, "Missing timings");
                if(command.id.equals("menu")) {
                    menus++;
                    brandsWithMenu.add(profile.brand);
                }
                commands++;
            }
        }
        int rows=0;
        for(String row:Files.readAllLines(Paths.get(args[1]),StandardCharsets.UTF_8)) {
            rows++;
            require(canonical.containsKey(row.split("\t",2)[0]),"Orphan projector profile");
        }
        require(commands==rows, "Catalog rows lost");
        require(profiles>=380 && commands>=5000 && menus>=290 && brandsWithMenu.size()>=90,
            "Unexpectedly little coverage: "+profiles+"/"+commands+"/"+menus+"/"+brandsWithMenu.size());
        require(brandsWithMenu.containsAll(java.util.Arrays.asList("InFocus","BenQ","Epson","Optoma")),
            "Missing a major projector brand");
        expectPayload(enhanced,"manual-0","menu","NECext:874e:02fd");
        expectPayload(enhanced,"manual-0","right","NECext:874e:12ed");
        expectPayload(enhanced,"manual-0","eco","NECext:874e:7788");
        expectPayload(enhanced,"manual-1","menu","NECext:874e:02fd");
        expectPayload(enhanced,"manual-1","source","NECext:874e:10ef");
        expectPayload(enhanced,"manual-1","exit","NECext:874e:50af");
        expectPayload(enhanced,"manual-1","power_on","NECext:874e:3ac5");
        expectPayload(enhanced,"manual-1","power_off","NECext:874e:39c6");
        expectPayload(enhanced,"manual-1","focus_near","NECext:874e:48b7");
        expectPayload(enhanced,"manual-1","hdbaset","NECext:874e:7a85");
        require(enhanced.forProfile("missing").isEmpty(), "Unknown key must have no commands");
        require(ProjectorCodes.empty().forProfile("manual-1").isEmpty(),"Nonempty fallback");
        try {
            enhanced.forProfile("manual-1").clear();
            throw new AssertionError("Mutable view");
        } catch(UnsupportedOperationException expected) {}
        String duplicate="manual-1\tmenu\tMenu\tNECext:874e:02fd\n";
        try {
            ProjectorCodes.load(new StringReader(duplicate+duplicate));
            throw new AssertionError("Accepted duplicate command");
        } catch(IOException expected) {}
        System.out.println("ProjectorCodesTest OK: "+profiles+" profiles, "+commands+
            " additional IR commands, "+menus+" menu buttons across "+brandsWithMenu.size()+" brands");
    }
}
