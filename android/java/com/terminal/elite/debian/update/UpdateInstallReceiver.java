package com.terminal.elite.debian.update;
import android.content.*;
/** Private explicit callback for the native installer. */
public final class UpdateInstallReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){UpdateInstaller.receive(c,i);}
}
