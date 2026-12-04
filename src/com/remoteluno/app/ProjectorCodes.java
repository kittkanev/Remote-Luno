package com.remoteluno.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ProjectorCodes {
    static final class Command {
        final String id;
        final String label;
        final String payload;

        private Command(String id, String label, String payload) {
            this.id=id;
            this.label=label;
            this.payload=payload;
        }

        boolean isPower() {
            return id.equals("power_on") || id.equals("power_off");
        }
    }

    private final Map<String,List<Command>> commands;

    private ProjectorCodes(Map<String,List<Command>> commands) {
        this.commands=Collections.unmodifiableMap(commands);
    }

    static ProjectorCodes empty() {
        return new ProjectorCodes(Collections.emptyMap());
    }

    static ProjectorCodes load(Reader source) throws IOException {
        Map<String,List<Command>> commands=new HashMap<>();
        Map<String,Set<String>> seen=new HashMap<>();
        int count=0;
        try(BufferedReader reader=new BufferedReader(source)) {
            String line;
            while((line=reader.readLine())!=null) {
                if(++count>65536 || line.length()>8192) throw new IOException("Projector catalog too large");
                String[] r=line.split("\t",-1);
                if(r.length!=4 || r[0].isEmpty() || r[1].isEmpty() || r[2].isEmpty() || r[3].isEmpty()
                    || !seen.computeIfAbsent(r[0], k->new HashSet<>()).add(r[1])) {
                    throw new IOException("Invalid projector catalog row " + count);
                }
                commands.computeIfAbsent(r[0], k->new ArrayList<>()).add(new Command(r[1],r[2],r[3]));
            }
        }
        commands.replaceAll((key,value)->Collections.unmodifiableList(value));
        return new ProjectorCodes(commands);
    }

    List<Command> forProfile(String key) {
        List<Command> result=commands.get(key);
        return result==null?Collections.emptyList():result;
    }
}
