package com.terminal.elite.debian.update;

import java.io.IOException;
import org.json.*;

/** Strict release metadata contract. Metadata is not a signature proof.
 * Installer must independently verify the APK and the pinned certificate. */
public final class ReleaseManifest {
    public static final String PACKAGE="com.terminal.elite";
    public static final String CERTIFICATE="9f543792feed96f5b7d95c83372744caf96bf2de47cd60194e4902438fb9d86d";
    public static final long MAX_APK_BYTES=256L*1024*1024;
    public final long versionCode,size,minSource;
    public final int minSdk,environmentSchema;
    public final String versionName,sha256;
    private ReleaseManifest(long code,String name,long size,String sha,int sdk,long source,int schema){
        versionCode=code;versionName=name;this.size=size;sha256=sha;minSdk=sdk;minSource=source;environmentSchema=schema;
    }
    private static void require(boolean condition,String message)throws IOException{if(!condition)throw new IOException(message);}
    private static long integer(JSONObject j,String field)throws JSONException,IOException{
        Object value=j.get(field);
        require(value instanceof Integer||value instanceof Long,"Campo numérico inválido: "+field);
        return ((Number)value).longValue();
    }
    public static ReleaseManifest parse(String json,long installed,int sdk,int supportedSchema)throws IOException{
        try{
            require(json.length()<=16384,"Manifesto excede limite");
            JSONObject j=new JSONObject(json);
            require(integer(j,"schema")==1,"Formato incompatível");
            require(PACKAGE.equals(j.getString("packageName"))&&PACKAGE.equals(j.getString("sharedUserId")),"Identidade incompatível");
            require(CERTIFICATE.equals(j.getString("certificateSha256")),"Certificado incompatível");
            require("arm64-v8a".equals(j.getString("abi")),"Arquitetura incompatível");
            long code=integer(j,"versionCode"),size=integer(j,"size"),source=integer(j,"minSourceVersionCode");
            long min=integer(j,"minSdk"),schema=integer(j,"environmentSchema");
            String sha=j.getString("sha256"),name=j.getString("versionName");
            require(code>installed&&code<=2100000000L,"Versão não superior");
            require(source>=1033&&source<=installed,"Origem não suportada");
            require(min>=29&&min<=sdk,"Android incompatível");
            require(schema==supportedSchema,"Migração não suportada");
            require(size>0&&size<=MAX_APK_BYTES&&sha.matches("[a-f0-9]{64}"),"Integridade inválida");
            require(name.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,79}"),"Nome de versão inválido");
            return new ReleaseManifest(code,name,size,sha,(int)min,source,(int)schema);
        }catch(JSONException|RuntimeException e){throw new IOException("Manifesto de atualização inválido",e);}
    }
}
