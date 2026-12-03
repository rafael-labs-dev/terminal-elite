package com.terminal.elite.debian;

import java.io.*;
import java.nio.file.*;
import java.util.List;

/** Real Android procfs in the guest namespace, via PRoot path translation.
 * This grants no kernel privileges and does not create a kernel mount.
 * SELinux, Android UID and kernel restrictions remain authoritative.
 * No fabricated files, data, or command wrappers. */
final class DebianKernelAccess {
    private DebianKernelAccess(){}
    static void appendProc(File root,List<String> args)throws IOException{
        Path host=Paths.get("/proc");
        Path guest=root.toPath().resolve("proc");
        if(!Files.isDirectory(host,LinkOption.NOFOLLOW_LINKS)||!host.toRealPath().equals(host)
            ||!Files.isDirectory(guest,LinkOption.NOFOLLOW_LINKS)||!guest.toRealPath().equals(guest))
            throw new IOException("Diretório /proc inválido; integração Linux não iniciada");
        args.add("-b");args.add("/proc:/proc!");
    }
    static boolean readable(String path){
        try(InputStream in=new FileInputStream(path)){return in.read()!=-1;}
        catch(IOException|SecurityException denied){return false;}
    }
}
