package com.terminal.elite.debian;

import android.system.Os;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.json.*;

/** Private, atomic diagnostic snapshot of the actual provisioner.
 * The ready marker and verified generation, not this journal, authorize launch. */
final class DebianProvisionJournal {
    private final Path base, target;
    private int completed;
    DebianProvisionJournal(File base){this.base=base.toPath();target=this.base.resolve("provision-state.json");}
    void record(int done,String state,String detail)throws IOException{
        if(done<0||done>5||done<completed)throw new IOException("Invalid provision milestone");
        if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Registro de preparação inválido");
        Path tmp=Files.createTempFile(base,"provision-state-",".tmp");
        try{
            Os.chmod(tmp.toString(),0600);
            byte[] bytes=new JSONObject().put("schema",1).put("completed",done)
                .put("state",state).put("detail",detail).toString().getBytes(StandardCharsets.UTF_8);
            try(FileOutputStream out=new FileOutputStream(tmp.toFile())){out.write(bytes);out.getFD().sync();}
            Files.move(tmp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            completed=done;
        }catch(JSONException|android.system.ErrnoException e){throw new IOException("Falha ao registrar a preparação",e);}
        finally{Files.deleteIfExists(tmp);}
    }
    void failed()throws IOException{record(completed,"failed","Preparação interrompida ou com falha; geração anterior preservada.");}
}
