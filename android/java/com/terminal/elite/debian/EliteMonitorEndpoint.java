package com.terminal.elite.debian;

import android.content.Context;
import com.terminal.elite.packages.PackageQuerySocket;
import java.io.Closeable;
import java.io.IOException;

/** Candidate private transport. Lifecycle is owned by the caller, not a service.
 * Reuses the existing same-real-UID, filesystem-only EPQ1 socket.
 * A blocked listener does not collect metrics or poll. */
public final class EliteMonitorEndpoint implements Closeable, EliteMonitorSessionScope.Endpoint {
    private final PackageQuerySocket socket;
    public EliteMonitorEndpoint(Context context) throws IOException {
        AndroidResourceSource source=new AndroidResourceSource(context);
        socket=new PackageQuerySocket(context,tokens->EliteMonitorQuery.query(source,tokens));
    }
    public String endpoint(){return socket.endpoint();}
    public boolean isClosed(){return socket.isClosed();}
    /** Recheck the filesystem endpoint before exposing only its private directory. */
    @Override public String pathForUid(int uid)throws IOException {
        if(uid!=android.os.Process.myUid()||uid<=0||socket.isClosed())
            throw new IOException("Monitor endpoint unavailable");
        java.io.File path=new java.io.File(socket.endpoint()), parent=path.getParentFile();
        if(parent==null||!path.getCanonicalFile().equals(path.getAbsoluteFile())||
                !parent.getCanonicalFile().equals(parent.getAbsoluteFile()))
            throw new IOException("Invalid monitor endpoint");
        try {
            android.system.StructStat s=android.system.Os.lstat(path.getPath());
            android.system.StructStat d=android.system.Os.lstat(parent.getPath());
            if(!android.system.OsConstants.S_ISSOCK(s.st_mode)||s.st_uid!=uid||(s.st_mode&0777)!=0600||
                !android.system.OsConstants.S_ISDIR(d.st_mode)||d.st_uid!=uid||(d.st_mode&0777)!=0700)
                throw new IOException("Unexpected monitor endpoint ownership or mode");
        }catch(android.system.ErrnoException e){throw new IOException("Monitor endpoint unavailable",e);}
        return path.getPath();
    }
    @Override public void close(){socket.close();}
}
