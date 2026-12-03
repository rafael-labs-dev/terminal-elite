package com.terminal.elite.product;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Real POSIX-accessible directory roots, not document-provider URIs.
 * App-private roots require no grant. Broader access is always user initiated
 * and is exposed only when declared and granted by Android. */
@SuppressWarnings("deprecation")
public final class StorageLocations {
    public static final class Location {
        public final File directory;
        public final String label;
        private Location(File directory,String label){this.directory=directory;this.label=label;}
    }
    private StorageLocations(){}
    private static boolean declared(Context c,String permission){
        try{
            PackageInfo info=c.getPackageManager().getPackageInfo(c.getPackageName(),PackageManager.GET_PERMISSIONS);
            if(info.requestedPermissions!=null)for(String value:info.requestedPermissions)
                if(permission.equals(value))return true;
        }catch(PackageManager.NameNotFoundException ignored){}
        return false;
    }
    public static boolean sharedGranted(Context c){
        if(Build.VERSION.SDK_INT>=30)
            return declared(c,Manifest.permission.MANAGE_EXTERNAL_STORAGE)&&Environment.isExternalStorageManager();
        if(Build.VERSION.SDK_INT==29&&!Environment.isExternalStorageLegacy())return false;
        return declared(c,Manifest.permission.READ_EXTERNAL_STORAGE)&&
            c.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)==PackageManager.PERMISSION_GRANTED;
    }
    public static boolean canRequestShared(Context c){
        if(sharedGranted(c))return false;
        if(Build.VERSION.SDK_INT>=30)return declared(c,Manifest.permission.MANAGE_EXTERNAL_STORAGE);
        if(Build.VERSION.SDK_INT==29&&!Environment.isExternalStorageLegacy())return false;
        return declared(c,Manifest.permission.READ_EXTERNAL_STORAGE);
    }
    public static boolean requestShared(Activity a){
        if(!canRequestShared(a))return false;
        try{
            if(Build.VERSION.SDK_INT>=30){
                Intent intent=new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.fromParts("package",a.getPackageName(),null));
                a.startActivity(intent);
            }else{
                ArrayList<String> permissions=new ArrayList<>();
                permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE);
                if(declared(a,Manifest.permission.WRITE_EXTERNAL_STORAGE))permissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
                a.requestPermissions(permissions.toArray(new String[0]),701);
            }
            return true;
        }catch(android.content.ActivityNotFoundException|SecurityException failure){return false;}
    }
    public static File appExternal(Context c)throws IOException{
        File base=c.getExternalFilesDir(null);
        if(base==null)return null;
        base=base.getCanonicalFile();
        File workspace=new File(base,"terminal");
        if(!workspace.isDirectory()&&!workspace.mkdir())return null;
        if(!workspace.getCanonicalFile().equals(workspace.getAbsoluteFile()))throw new IOException("External workspace is a link");
        return DirectoryPicker.requireDirectory(base,workspace);
    }
    public static List<Location> available(Context c,File home)throws IOException{
        ArrayList<Location> roots=new ArrayList<>();
        roots.add(new Location(DirectoryPicker.requireDirectory(home,home),"~ (ambiente privado)"));
        try{
            File external=appExternal(c);
            if(external!=null)roots.add(new Location(external,"Pasta externa do Terminal Elite"));
        }catch(IOException|SecurityException ignored){}
        if(sharedGranted(c)){
            try{
                File shared=Environment.getExternalStorageDirectory();
                roots.add(new Location(DirectoryPicker.requireDirectory(shared,shared),"Armazenamento compartilhado"));
            }catch(IOException|SecurityException ignored){}
        }
        return Collections.unmodifiableList(roots);
    }
    public static File resolve(Context c,File home,File candidate)throws IOException{
        for(Location root:available(c,home)){
            try{return DirectoryPicker.requireDirectory(root.directory,candidate);}
            catch(IOException|SecurityException ignored){}
        }
        throw new IOException("Directory outside currently accessible roots");
    }
}
