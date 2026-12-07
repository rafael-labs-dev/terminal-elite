package com.terminal.elite.debian;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Fixed, versioned read-only operation; no shell, paths or user parameters. */
public final class EliteMonitorQuery {
    public static final int MAX_RESPONSE=8192;
    private EliteMonitorQuery(){}
    public static String query(EliteSystemMonitor.Source source,String[] tokens)throws IOException{
        if(tokens==null||tokens.length!=2||!"info".equals(tokens[0])
            ||!"system-monitor-v1".equals(tokens[1]))throw new IllegalArgumentException("Unsupported monitor query");
        String response=EliteSystemMonitor.collect(source).toJson()+"\n";
        if(response.getBytes(StandardCharsets.UTF_8).length>MAX_RESPONSE)
            throw new IOException("Monitor response too large");
        return response;
    }
}
