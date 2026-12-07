package com.terminal.elite.debian;

import android.content.Context;
import com.terminal.elite.packages.PackageQuerySocket;
import java.io.Closeable;
import java.io.IOException;

/** Candidate private transport. Lifecycle is owned by the caller, not a service.
 * Reuses the existing same-real-UID, filesystem-only EPQ1 socket.
 * A blocked listener does not collect metrics or poll. */
public final class EliteMonitorEndpoint implements Closeable {
    private final PackageQuerySocket socket;
    public EliteMonitorEndpoint(Context context) throws IOException {
        AndroidResourceSource source=new AndroidResourceSource(context);
        socket=new PackageQuerySocket(context,tokens->EliteMonitorQuery.query(source,tokens));
    }
    public String endpoint(){return socket.endpoint();}
    public boolean isClosed(){return socket.isClosed();}
    @Override public void close(){socket.close();}
}
