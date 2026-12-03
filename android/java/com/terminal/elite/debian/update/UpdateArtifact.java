package com.terminal.elite.debian.update;

import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import com.android.apksig.ApkVerifier;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import javax.net.ssl.HttpsURLConnection;

/** Downloads into app-private staging. APK trust does not come from the
 * release JSON: cryptographic verification and permanent certificate pin
 * are independently required before use. No installer is invoked here. */
public final class UpdateArtifact {
    private UpdateArtifact(){}
    public interface Progress { void bytes(long received,long total)throws IOException; }
    private static void require(boolean ok,String message)throws IOException{if(!ok)throw new IOException(message);}
    static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder();for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();
    }
    private static MessageDigest digest()throws IOException{
        try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IOException(e);}
    }
    static boolean redirectAllowed(URL u){
        return "https".equals(u.getProtocol())&&u.getUserInfo()==null&&(u.getPort()==-1||u.getPort()==443)
            &&u.getRef()==null&&("release-assets.githubusercontent.com".equals(u.getHost())||"objects.githubusercontent.com".equals(u.getHost()));
    }
    private static HttpsURLConnection open(String tag,String name)throws IOException{
        URL url=new URL(ReleaseRepository.assetUrl(tag,name));
        for(int i=0;i<=3;i++){
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent","Terminal-Elite");
            c.setRequestProperty("Accept-Encoding","identity");
            boolean accepted=false;
            try{
                int code=c.getResponseCode();
                if(code==200){accepted=true;return c;}
                if(code==301||code==302||code==303||code==307||code==308){
                    String location=c.getHeaderField("Location");
                    require(location!=null&&location.length()<8192,"Redirecionamento inválido");
                    URL next=new URL(url,location);
                    require(redirectAllowed(next),"Destino de download não autorizado");url=next;
                }else throw new IOException("Download HTTP "+code);
            }finally{if(!accepted)c.disconnect();}
        }
        throw new IOException("Redirecionamentos excedidos");
    }
    public static ReleaseManifest manifest(Context c,ReleaseRepository.Release release)throws IOException{
        require(ReleaseManifest.PACKAGE.equals(c.getPackageName()),"Canal oficial indisponível em versão de teste");
        require(release.manifestUrl!=null&&release.apkUrl!=null,"Release incompleta");
        long installed=requireInstalled(c).getLongVersionCode();
        HttpsURLConnection connection=open(release.tag,"terminal-elite-release.json");
        try(InputStream in=connection.getInputStream()){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;
            while((n=in.read(buf))!=-1){require(bytes.size()+n<=16384,"Manifesto excede limite");bytes.write(buf,0,n);}
            return ReleaseManifest.parse(new String(bytes.toByteArray(),java.nio.charset.StandardCharsets.UTF_8),installed,Build.VERSION.SDK_INT,1);
        }finally{connection.disconnect();}
    }
    static void copyVerified(InputStream in,OutputStream out,long expected,String hash,Progress progress)throws IOException{
        require(expected>0&&expected<=ReleaseManifest.MAX_APK_BYTES&&hash.matches("[a-f0-9]{64}"),"Tamanho/hash inválido");
        MessageDigest md=digest();byte[] buffer=new byte[65536];long received=0;int n;
        while((n=in.read(buffer))!=-1){
            require(!Thread.currentThread().isInterrupted(),"Download cancelado");
            require(n>0&&n<=expected-received,"APK excede tamanho declarado");
            out.write(buffer,0,n);md.update(buffer,0,n);received+=n;progress.bytes(received,expected);
        }
        require(received==expected&&MessageDigest.isEqual(md.digest(),decode(hash)),"APK incompleto ou adulterado");
    }
    private static byte[] decode(String hash){
        byte[] out=new byte[hash.length()/2];for(int i=0;i<out.length;i++)out[i]=(byte)Integer.parseInt(hash.substring(i*2,i*2+2),16);return out;
    }
    static void verifyBytes(File apk,long size,String sha)throws IOException{
        require(Files.isRegularFile(apk.toPath(),LinkOption.NOFOLLOW_LINKS),"APK inválido");
        try(InputStream in=new FileInputStream(apk)){copyVerified(in,new OutputStream(){@Override public void write(int b){}@Override public void write(byte[] b,int o,int n){}},size,sha,(n,t)->{});}
    }
    static String verifiedCertificate(File apk)throws IOException{
        try{
            // Check both the supported v2 and v3 platform ranges, not only
            // the highest available signature scheme on this device.
            ApkVerifier.Result v2=new ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(24).setMaxCheckedPlatformVersion(27).build().verify();
            ApkVerifier.Result v3=new ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(28).setMaxCheckedPlatformVersion(Math.max(35,Build.VERSION.SDK_INT)).build().verify();
            require(v2.isVerified()&&v2.isVerifiedUsingV2Scheme()&&v3.isVerified()&&v3.isVerifiedUsingV3Scheme(),"Assinatura criptográfica inválida");
            require(v2.getSignerCertificates().size()==1&&v3.getSignerCertificates().size()==1,"Quantidade de signatários inválida");
            String first=hex(digest().digest(v2.getSignerCertificates().get(0).getEncoded()));
            String second=hex(digest().digest(v3.getSignerCertificates().get(0).getEncoded()));
            require(first.equals(second),"Certificados divergentes");
            return first;
        }catch(GeneralSecurityException|com.android.apksig.apk.ApkFormatException|RuntimeException e){throw new IOException("Falha na verificação criptográfica",e);}
    }
    static void requireCertificate(File apk,String pin)throws IOException{
        require(verifiedCertificate(apk).equals(pin),"Certificado de assinatura não autorizado");
    }
    @SuppressWarnings("deprecation")
    private static PackageInfo installed(Context c)throws IOException{
        try{return c.getPackageManager().getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);}
        catch(PackageManager.NameNotFoundException e){throw new IOException("Pacote instalado indisponível",e);}
    }
    @SuppressWarnings("deprecation")
    static PackageInfo requireInstalled(Context c)throws IOException{
        require(ReleaseManifest.PACKAGE.equals(c.getPackageName()),"Identidade de produção obrigatória");
        PackageInfo current=installed(c);
        require(ReleaseManifest.PACKAGE.equals(current.sharedUserId),"UID instalado incompatível");
        require(current.signingInfo!=null&&!current.signingInfo.hasMultipleSigners()&&current.signingInfo.getApkContentsSigners().length==1
            &&hex(digest().digest(current.signingInfo.getApkContentsSigners()[0].toByteArray())).equals(ReleaseManifest.CERTIFICATE),"Certificado instalado incompatível");
        return current;
    }
    @SuppressWarnings("deprecation")
    public static void verifyOfficial(Context c,File apk,ReleaseManifest m)throws IOException{
        PackageInfo current=requireInstalled(c);
        require(current.getLongVersionCode()>=m.minSource&&current.getLongVersionCode()<m.versionCode,"Versão instalada incompatível");
        verifyBytes(apk,m.size,m.sha256);
        requireCertificate(apk,ReleaseManifest.CERTIFICATE);
        PackageInfo archive=c.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(),0);
        require(archive!=null&&archive.applicationInfo!=null&&ReleaseManifest.PACKAGE.equals(archive.packageName)
            &&ReleaseManifest.PACKAGE.equals(archive.sharedUserId)&&archive.getLongVersionCode()==m.versionCode
            &&m.versionName.equals(archive.versionName)&&archive.applicationInfo.minSdkVersion==m.minSdk
            &&m.minSdk<=Build.VERSION.SDK_INT&&archive.applicationInfo.targetSdkVersion>=35,"Metadados do APK incompatíveis");
        require(Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a"),"Dispositivo não ARM64");
        try(ZipFile z=new ZipFile(apk)){
            Set<String> names=new HashSet<>();boolean nativeLib=false;
            Enumeration<? extends ZipEntry> entries=z.entries();
            while(entries.hasMoreElements()){
                String n=entries.nextElement().getName();
                require(names.add(n),"Entrada duplicada no APK");
                if(n.startsWith("lib/")&&n.endsWith(".so")){
                    require(n.startsWith("lib/arm64-v8a/"),"ABI do APK incompatível");nativeLib=true;
                }
            }
            require(nativeLib,"Bibliotecas ARM64 ausentes");
        }
        verifyBytes(apk,m.size,m.sha256);
    }
    public static File download(Context c,ReleaseRepository.Release release,ReleaseManifest m,Progress progress)throws IOException{
        require(ReleaseManifest.PACKAGE.equals(c.getPackageName())&&release.apkUrl!=null,"Canal oficial obrigatório");
        File parent=c.getCacheDir();
        require(parent.getUsableSpace()>m.size+256L*1024*1024,"Espaço insuficiente para atualizar");
        File staged=File.createTempFile("elite-update-",".apk",parent);boolean success=false;
        try{
            HttpsURLConnection connection=open(release.tag,"Terminal-Elite.apk");
            try(InputStream in=connection.getInputStream();FileOutputStream out=new FileOutputStream(staged)){
                long length=connection.getContentLengthLong();require(length<0||length==m.size,"Tamanho HTTP divergente");
                copyVerified(in,out,m.size,m.sha256,progress);out.getFD().sync();
            }finally{connection.disconnect();}
            verifyOfficial(c,staged,m);success=true;return staged;
        }finally{if(!success)Files.deleteIfExists(staged.toPath());}
    }
}
