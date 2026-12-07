package com.terminal.elite.debian;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class EliteMonitorLaunchSmoke {
    private static int count;
    private static void check(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
        count++;System.out.println("ELITE_MONITOR_LAUNCH_CASE_OK "+label);
    }
    private interface Attempt {void run()throws IOException;}
    private static void reject(Attempt run,String label)throws IOException{
        boolean failed=false;
        try{run.run();}catch(IOException expected){failed=true;}
        check(failed,label);
    }
    private static Path executable(Path path)throws IOException{
        Files.createDirectories(path.getParent());Files.write(path,new byte[]{1,2,3});
        if(!path.toFile().setExecutable(true,false))throw new IOException("Fixture chmod");
        return path;
    }
    public static void main(String[] ignored)throws Exception{
        Path temp=Files.createTempDirectory("elite-monitor-launch").toRealPath();
        try{
            Path root=Files.createDirectory(temp.resolve("root"));
            Path cli=executable(root.resolve("usr/bin/elite-info"));
            Path client=executable(root.resolve("usr/lib/terminal-elite/elite-monitor-client"));
            Path mount=Files.createDirectories(root.resolve("run/terminal-elite-monitor"));
            Path socket=Files.write(Files.createDirectory(temp.resolve("pq-fixture")).resolve("s"),new byte[]{1});
            int[] opened={0},closed={0};
            EliteMonitorSessionScope.Factory factory=()->{
                opened[0]++;
                return new EliteMonitorSessionScope.Endpoint(){
                    private boolean ended;
                    public String pathForUid(int uid)throws IOException{
                        if(uid!=10437||ended)throw new IOException("Invalid fixture UID");return socket.toString();
                    }
                    public boolean isClosed(){return ended;}
                    public void close(){if(!ended){ended=true;closed[0]++;}}
                };
            };
            String[] original={"/private/proot","-i","1000:1000","-r",root.toString(),"-w","/home/rafa",
                "-b","/dev/null:/dev/null","/usr/bin/env","-i","PATH=/usr/sbin:/usr/bin:/sbin:/bin",
                "HOME=/home/rafa","PS1=original","PROMPT_COMMAND=original","/bin/bash","--noprofile","--norc","-i"};
            File guest=root.toFile();
            try(EliteMonitorSessionScope scope=new EliteMonitorSessionScope(factory)){
                reject(()->scope.acquire(false,guest,original,10437),"legacy_no_activation");
                check(opened[0]==0,"legacy_no_endpoint");
                reject(()->scope.acquire(true,guest,original,0),"root_uid_rejected");
                Files.write(mount.resolve("user-file"),new byte[]{7});
                reject(()->scope.acquire(true,guest,original,10437),"collision_rejected");
                check(Files.readAllBytes(mount.resolve("user-file"))[0]==7,"collision_preserved");
                Files.delete(mount.resolve("user-file"));
                Path saved=client.resolveSibling("saved");
                Files.move(client,saved);
                reject(()->scope.acquire(true,guest,original,10437),"missing_client");
                Files.createSymbolicLink(client,saved);
                reject(()->scope.acquire(true,guest,original,10437),"symlink_client");
                Files.delete(client);Files.move(saved,client);
                String[] injected=original.clone();injected[12]="ELITE_MONITOR_UID=1000";
                reject(()->scope.acquire(true,guest,injected,10437),"duplicate_environment");
                String[] overlap=original.clone();overlap[8]="/private:/run";
                reject(()->scope.acquire(true,guest,overlap,10437),"overlapping_bind");
                String[] wrong=original.clone();wrong[4]="/elsewhere";
                reject(()->scope.acquire(true,guest,wrong,10437),"wrong_root");
                check(opened[0]==0,"invalid_plan_no_endpoint");
                reject(()->scope.acquire(true,guest,original,1000),"endpoint_uid_rejected");
                check(opened[0]==1&&closed[0]==1,"failed_launch_releases_endpoint");
                Path extra=Files.write(socket.resolveSibling("unrelated"),new byte[]{9});
                reject(()->scope.acquire(true,guest,original,10437),"private_directory_extra_file_rejected");
                check(Files.readAllBytes(extra)[0]==9&&opened[0]==2&&closed[0]==2,"extra_file_preserved_and_endpoint_released");
                Files.delete(extra);
                EliteMonitorSessionScope.Lease a=scope.acquire(true,guest,original,10437);
                EliteMonitorSessionScope.Lease b=scope.acquire(true,guest,original,10437);
                check(opened[0]==3&&closed[0]==2,"shared_endpoint_two_sessions");
                List<String> args=new ArrayList<>(Arrays.asList(a.argv()));
                int i=args.indexOf("/usr/bin/env");
                check(args.get(i-2).equals("-b")&&args.get(i-1).equals(socket.getParent()+":/run/terminal-elite-monitor"),
                    "private_directory_only");
                check(args.remove("ELITE_MONITOR_UID=10437")&&args.remove("ELITE_MONITOR_SOCKET=/run/terminal-elite-monitor/s"),
                    "real_uid_and_guest_socket");
                args.remove(i-1);args.remove(i-2);
                check(args.equals(Arrays.asList(original)),"prompt_path_argv_preserved");
                String[] changed=a.argv();changed[0]="altered";
                check(a.argv()[0].equals(original[0]),"immutable_lease");
                a.close();a.close();check(closed[0]==2,"first_close_keeps_shared_endpoint");
                b.close();check(closed[0]==3,"last_close_revokes_endpoint");
                check(Arrays.equals(Files.readAllBytes(cli),new byte[]{1,2,3})&&
                    Arrays.equals(Files.readAllBytes(client),new byte[]{1,2,3}),"managed_files_unchanged");
            }
            EliteMonitorSessionScope scope=new EliteMonitorSessionScope(factory);
            EliteMonitorSessionScope.Lease lease=scope.acquire(true,guest,original,10437);
            scope.close();lease.close();
            check(opened[0]==4&&closed[0]==4,"scope_shutdown_idempotent");
            reject(()->scope.acquire(true,guest,original,10437),"closed_scope_refuses_launch");
        }finally{
            try(java.util.stream.Stream<Path> paths=Files.walk(temp)){
                for(Path p:(Iterable<Path>)paths.sorted(java.util.Comparator.reverseOrder())::iterator)Files.deleteIfExists(p);
            }
        }
        System.out.println("ELITE_MONITOR_LAUNCH_OK "+count);
    }
}
