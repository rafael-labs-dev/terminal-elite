package com.terminal.elite.debian.update;
import android.app.*;
import android.content.Context;
import android.os.Bundle;
import java.io.*;
import java.net.URL;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Arrays;

public final class UpdateArtifactInstrumentation extends Instrumentation{
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private static void check(boolean b,String m)throws IOException{if(!b)throw new IOException(m);}
    private interface Operation{void run()throws Exception;}
    private static void reject(Operation o)throws Exception{
        boolean refused=false;try{o.run();}catch(IOException expected){refused=true;}
        check(refused,"Invalid input accepted");
    }
    @Override public void onStart(){
        Bundle out=new Bundle();int status=Activity.RESULT_CANCELED;File tmp=null;
        try{
            Context c=getTargetContext();check(c.getPackageName().equals("com.terminal.elite.debian.audit"),"Audit only");
            byte[] bytes="ELITE_VERIFIED_STREAM".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            String hash=UpdateArtifact.hex(MessageDigest.getInstance("SHA-256").digest(bytes));
            ByteArrayOutputStream target=new ByteArrayOutputStream();
            long[] last={0};
            UpdateArtifact.copyVerified(new ByteArrayInputStream(bytes),target,bytes.length,hash,(done,total)->{check(total==bytes.length&&done>last[0],"Invalid progress");last[0]=done;});
            check(Arrays.equals(bytes,target.toByteArray())&&last[0]==bytes.length,"Stream mismatch");
            reject(()->UpdateArtifact.copyVerified(new ByteArrayInputStream(bytes),new ByteArrayOutputStream(),bytes.length-1,hash,(n,t)->{}));
            reject(()->UpdateArtifact.copyVerified(new ByteArrayInputStream(bytes),new ByteArrayOutputStream(),bytes.length+1,hash,(n,t)->{}));
            reject(()->UpdateArtifact.copyVerified(new ByteArrayInputStream(bytes),new ByteArrayOutputStream(),bytes.length,hash.replace('a','b'),(n,t)->{}));
            check(UpdateArtifact.redirectAllowed(new URL("https://release-assets.githubusercontent.com/file?token=test")),"Official redirect refused");
            for(String u:new String[]{"http://release-assets.githubusercontent.com/file","https://release-assets.githubusercontent.com.example.org/file","https://user@objects.githubusercontent.com/file","https://objects.githubusercontent.com:444/file","https://example.org/file"})
                check(!UpdateArtifact.redirectAllowed(new URL(u)),"Unsafe redirect accepted");
            out.putString("stream","ELITE_UPDATE_STREAM_SIZE_HASH_PROGRESS_AND_REDIRECTS_OK");
            File installed=new File(c.getApplicationInfo().sourceDir);
            String pin=UpdateArtifact.verifiedCertificate(installed);
            check(pin.matches("[a-f0-9]{64}")&&!pin.equals(ReleaseManifest.CERTIFICATE),"Unexpected signing pin");
            reject(()->UpdateArtifact.requireCertificate(installed,ReleaseManifest.CERTIFICATE));
            UpdateArtifact.requireCertificate(installed,pin);
            out.putString("signature","ELITE_REAL_APKSIG_V2_V3_AND_WRONG_PIN_OK");
            tmp=File.createTempFile("audit-tampered-",".apk",c.getCacheDir());
            Files.copy(installed.toPath(),tmp.toPath(),StandardCopyOption.REPLACE_EXISTING);
            try(RandomAccessFile edit=new RandomAccessFile(tmp,"rw")){edit.seek(4096);int value=edit.read();edit.seek(4096);edit.write(value^1);}
            final File tampered=tmp;
            reject(()->UpdateArtifact.verifiedCertificate(tampered));
            out.putString("tamper","ELITE_CRYPTOGRAPHIC_TAMPER_REJECTED_OK");
            status=Activity.RESULT_OK;
        }catch(Exception|AssertionError|LinkageError e){out.putString("failure",e.toString());}
        finally{if(tmp!=null&&!tmp.delete())status=Activity.RESULT_CANCELED;}
        finish(status,out);
    }
}
