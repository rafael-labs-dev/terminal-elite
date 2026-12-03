package com.terminal.elite.debian.update;

import android.content.SharedPreferences;

/** A reminder postpones one release without changing the update or session state. */
final class UpdateReminder {
    static final long DELAY_MS=24L*60*60*1000;
    private static final String VERSION="snoozedVersion";
    private static final String UNTIL="snoozedUntil";
    private UpdateReminder(){}
    static synchronized boolean postpone(SharedPreferences prefs,long version,long now){
        return prefs.edit().putLong(VERSION,version).putLong(UNTIL,now+DELAY_MS)
            .remove("lastOfferReminder").remove("lastNotifiedReminder").commit();
    }
    static synchronized boolean postponed(SharedPreferences prefs,long version,long now){
        return prefs.getLong(VERSION,0)==version&&now<prefs.getLong(UNTIL,0);
    }
    static synchronized boolean canShow(SharedPreferences prefs,String channel,long version,long now){
        long seen=prefs.getLong(channel,0);
        if(seen>version||postponed(prefs,version,now))return false;
        return seen<version||(prefs.getLong(VERSION,0)==version&&!prefs.getBoolean(channel+"Reminder",false));
    }
    static synchronized boolean shown(SharedPreferences prefs,String channel,long version,long now){
        if(!canShow(prefs,channel,version,now))return false;
        SharedPreferences.Editor edit=prefs.edit().putLong(channel,version);
        if(prefs.getLong(VERSION,0)==version)edit.putBoolean(channel+"Reminder",true);
        return edit.commit();
    }
}
