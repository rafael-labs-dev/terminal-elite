package com.terminal.elite.debian;

import android.content.Context;
import android.system.Os;
import android.system.ErrnoException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Exact, authenticated Debian security packages for new offline generations.
 * Never modifies an existing generation or executes an unverified asset. */
final class DebianSecurityBootstrap {
    static final String ID="security-20261202";
    private static final String[][] PACKAGES={
        {"libzstd1","1.5.7+dfsg-1+deb13u1","ab5ad90f986b315bfa12be50f438aa3453e32da3b29540844d2d847800d2ce08","266336"},
        {"login.defs","1:4.17.4-2+deb13u1","5573474d7bdfab60b27abdb6cbd5c5d4bf898e86d17fd8956eed6a4ebf1a4246","186196"},
        {"passwd","1:4.17.4-2+deb13u1","49acfe766c3dea4f760e330ff9f1142c052ba2198442a35ad7d22ecf65508f6f","1206524"}
    };
    private static void require(boolean b,String message)throws IOException{if(!b)throw new IOException(message);}
    private static String hex(byte[] bytes){
        StringBuilder b=new StringBuilder();for(byte v:bytes)b.append(String.format(Locale.ROOT,"%02x",v&255));return b.toString();
    }
    static void apply(Context c,DebianEnvironment env)throws IOException{
        Path tmp=env.root().toPath().resolve("tmp");
        require(Files.isDirectory(tmp,LinkOption.NOFOLLOW_LINKS)&&tmp.toRealPath().equals(tmp),"Diretório temporário Debian inválido");
        Path stage=Files.createTempDirectory(tmp,"elite-security-");
        List<Path> copied=new ArrayList<>();
        List<String> argv=new ArrayList<>(Arrays.asList("/usr/bin/dpkg","--force-confold","--install"));
        try{
            Os.chmod(stage.toString(),0700);
            for(String[] p:PACKAGES){
                Path file=stage.resolve(p[0]+".deb");
                copied.add(file);
                MessageDigest digest=MessageDigest.getInstance("SHA-256");
                int expected=Integer.parseInt(p[3]);long total=0;
                try(InputStream in=c.getAssets().open("security/"+p[0]+".deb");OutputStream out=Files.newOutputStream(file,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                    byte[] buffer=new byte[65536];int n;
                    while((n=in.read(buffer))!=-1){total+=n;require(total<=expected,"Pacote de segurança excedeu o tamanho previsto");digest.update(buffer,0,n);out.write(buffer,0,n);}
                }
                requirePackageIntegrity(total,expected,hex(digest.digest()),p[2]);
                Os.chmod(file.toString(),0600);
                argv.add("/tmp/"+stage.getFileName()+"/"+file.getFileName());
            }
            DebianAccount a=new DebianAccount(c,env);
            a.root(120,argv.toArray(new String[0]));
            verify(a);
            for(Path file:copied)Files.delete(file);
            Files.delete(stage);
        }catch(ErrnoException|NoSuchAlgorithmException e){throw new IOException("Falha na preparação das correções de segurança",e);}
        // On failure preserve the staging generation for diagnosis; never publish it.
    }
    static void requirePackageIntegrity(long actual,long expected,String actualHash,String expectedHash)throws IOException{
        require(actual==expected&&expectedHash.equals(actualHash),"Integridade de pacote de segurança divergente");
    }
    static void verify(DebianAccount a)throws IOException{
        for(String[] p:PACKAGES){
            String result=a.root(20,"/usr/bin/dpkg-query","-W","-f=${Status}\\n${Version}",p[0]).trim();
            require(result.equals("install ok installed\n"+p[1]),"Versão de segurança não confirmada: "+p[0]);
        }
        require(a.root(30,"/usr/bin/dpkg","--audit").trim().isEmpty(),"DPKG requer recuperação");
        a.root(30,"/usr/bin/apt-get","check");
        String all=a.root(30,"/usr/bin/dpkg-query","-W","-f=${db:Status-Abbrev} ${Package}\\n");
        long installed=Arrays.stream(all.split("\n")).filter(s->s.startsWith("ii ")).count();
        require(installed==78,"Inventário essencial alterado após correções");
    }
}
