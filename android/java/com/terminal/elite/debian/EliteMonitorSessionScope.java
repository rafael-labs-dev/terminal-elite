package com.terminal.elite.debian;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * Candidate session integration contract. Only the future verified managed
 * generation may activate it. Does not install files, modify rootfs/HOME,
 * start a service, or schedule collection. Caller owns session close events.
 */
public final class EliteMonitorSessionScope implements Closeable {
    public interface Endpoint extends Closeable {
        String pathForUid(int uid)throws IOException;
        boolean isClosed();
        @Override void close();
    }
    public interface Factory { Endpoint open()throws IOException; }
    private static final String GUEST_DIR="/run/terminal-elite-monitor";
    private final Factory factory;
    private Endpoint endpoint;
    private int leases;
    private boolean closed;

    public EliteMonitorSessionScope(Factory factory){
        this.factory=java.util.Objects.requireNonNull(factory);
    }
    private static void require(boolean condition,String reason)throws IOException{
        if(!condition)throw new IOException(reason);
    }
    private static Path exact(File file)throws IOException{
        Path p=file.toPath().toAbsolutePath();
        require(p.equals(p.toRealPath()),"Noncanonical monitor path");
        return p;
    }
    private static Path managedFile(Path root,String name)throws IOException{
        Path p=exact(root.resolve(name).toFile());
        require(p.startsWith(root)&&Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&Files.isExecutable(p),
            "Managed monitor file absent or not executable");
        return p;
    }
    private static boolean overlaps(String a,String b){
        return a.equals(b)||a.equals("/")||b.equals("/")||a.startsWith(b+"/")||b.startsWith(a+"/");
    }
    private static int validate(boolean managedVerified,File root,String[] argv,int uid)throws IOException{
        require(managedVerified&&uid>0,"Managed monitor generation not approved");
        Path base=exact(root);
        require(Files.isDirectory(base,LinkOption.NOFOLLOW_LINKS),"Invalid guest root");
        managedFile(base,"usr/bin/elite-info");
        managedFile(base,"usr/lib/terminal-elite/elite-monitor-client");
        Path destination=exact(base.resolve(GUEST_DIR.substring(1)).toFile());
        require(destination.startsWith(base)&&Files.isDirectory(destination,LinkOption.NOFOLLOW_LINKS),
            "Missing reserved monitor mount");
        try(Stream<Path> children=Files.list(destination)){
            require(!children.findAny().isPresent(),"Reserved monitor mount not empty");
        }
        int env=-1,roots=0,paths=0;
        for(int i=0;i<argv.length;i++){
            String a=argv[i];
            require(a!=null,"Invalid launch argument");
            if(a.equals("/usr/bin/env")&&i+1<argv.length&&argv[i+1].equals("-i")){
                require(env<0,"Ambiguous guest environment");env=i;
            }
            if(a.startsWith("ELITE_MONITOR_SOCKET=")||a.startsWith("ELITE_MONITOR_UID="))
                throw new IOException("Existing monitor environment");
        }
        require(env>=1&&env+2<argv.length,"Missing isolated guest environment");
        for(int i=1;i<env;i++){
            if(argv[i].equals("-r")){
                require(i+1<env&&argv[++i].equals(base.toString()),"Unexpected guest root");roots++;
            }else if(argv[i].equals("-b")){
                require(i+1<env,"Invalid existing bind");
                String bind=argv[++i],target=bind.substring(bind.lastIndexOf(':')+1);
                if(target.endsWith("!"))target=target.substring(0,target.length()-1);
                require(!overlaps(target,GUEST_DIR),"Existing bind overlaps reserved monitor mount");
            }
        }
        for(int i=env+2;i<argv.length;i++){
            if(argv[i].startsWith("PATH=")){
                require(Arrays.asList(argv[i].substring(5).split(":",-1)).contains("/usr/bin"),
                    "Managed CLI absent from guest PATH");paths++;
            }
        }
        require(roots==1&&paths==1,"Ambiguous guest launch");
        return env;
    }
    private static String[] decorate(String[] argv,int env,String hostSocket,int uid)throws IOException{
        File socket=new File(hostSocket);
        require(socket.isAbsolute()&&"s".equals(socket.getName())&&socket.getParentFile()!=null,
            "Invalid socket address");
        Path path=exact(socket),parent=exact(socket.getParentFile());
        String host=parent.toString();
        require(path.getParent().equals(parent)&&!host.contains(":")&&!host.contains("!")&&
            !host.contains("\n")&&!host.contains("\r"),"Invalid private socket directory");
        try(Stream<Path> children=Files.list(parent)){
            require(children.allMatch(p->p.equals(path)),"Unexpected content in private socket directory");
        }
        List<String> args=new ArrayList<>(Arrays.asList(argv));
        args.add(env,"-b");args.add(env+1,host+":"+GUEST_DIR);
        args.add(env+4,"ELITE_MONITOR_SOCKET="+GUEST_DIR+"/s");
        args.add(env+5,"ELITE_MONITOR_UID="+uid);
        return args.toArray(new String[0]);
    }
    /** The managed generation and installed asset hashes must already have
     * been verified by the caller. Legacy generation must always pass false. */
    public synchronized Lease acquire(boolean managedVerified,File root,String[] argv,int realUid)throws IOException{
        require(!closed,"Monitor scope closed");
        String[] original=argv.clone();
        int env=validate(managedVerified,root,original,realUid);
        boolean created=false;
        try{
            if(endpoint==null){endpoint=factory.open();created=true;}
            require(endpoint!=null&&!endpoint.isClosed(),"Monitor endpoint unavailable");
            String[] decorated=decorate(original,env,endpoint.pathForUid(realUid),realUid);
            leases++;
            return new Lease(this,decorated);
        }catch(IOException|RuntimeException failure){
            if(created&&leases==0){closeEndpoint();}
            throw failure;
        }
    }
    private void closeEndpoint(){
        Endpoint old=endpoint;endpoint=null;
        if(old!=null)old.close();
    }
    private synchronized void release(){
        if(closed)return;
        if(leases>0&&--leases==0)closeEndpoint();
    }
    @Override public synchronized void close(){
        if(closed)return;closed=true;leases=0;closeEndpoint();
    }
    public static final class Lease implements Closeable{
        private final EliteMonitorSessionScope scope;
        private final String[] argv;
        private boolean released;
        private Lease(EliteMonitorSessionScope scope,String[] argv){this.scope=scope;this.argv=argv;}
        public String[] argv(){return argv.clone();}
        @Override public synchronized void close(){if(!released){released=true;scope.release();}}
    }
}
