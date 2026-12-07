package com.terminal.elite.debian.update;

/** UI decisions; executor independently enforces package and session safety. */
public final class UpdateFlowPolicy {
    private UpdateFlowPolicy(){}
    public enum Step { UNAVAILABLE, WAIT_FOR_SESSIONS, REQUEST_PERMISSION, SUBMIT }
    public static boolean showInstall(boolean verified,boolean eligible){return verified&&eligible;}
    public static boolean keepOpen(boolean downloading,boolean verified,boolean installing){return downloading||verified||installing;}
    public static Step next(boolean verified,boolean eligible,int workers,boolean allowed){
        if(!showInstall(verified,eligible))return Step.UNAVAILABLE;
        if(workers!=0)return Step.WAIT_FOR_SESSIONS;
        return allowed?Step.SUBMIT:Step.REQUEST_PERMISSION;
    }
}
