package com.terminal.elite.engine;

/** Real PTY fixture issues terminal queries and verifies exact replies. */
public final class QueryBridgeSmoke {
    public static void main(String[] args) throws Exception {
        if(args.length!=1) throw new IllegalArgumentException("fixture path");
        String[] env={"PATH=/usr/bin:/bin","TERM=xterm"};
        SessionController a=new SessionController(args[0],new String[]{"query_smoke","--fixture"},env,"/",4,40);
        SessionController b=new SessionController(args[0],new String[]{"query_smoke","--fixture"},env,"/",4,40);
        try {
            for(SessionController c:new SessionController[]{a,b}) {
                if(!c.awaitTermination(5000) || c.state()!=SessionController.State.EXITED ||
                    c.exitCode()==null || c.exitCode()!=0 ||
                    c.frame()==null || c.frame().codepoint(0,0)!='O' || c.frame().codepoint(0,1)!='K')
                    throw new AssertionError("Query round trip failed: "+c.failure());
            }
        } finally {a.close();b.close();}
        System.out.println("Query bridge: exact automatic replies through two isolated controllers passed.");
    }
}
