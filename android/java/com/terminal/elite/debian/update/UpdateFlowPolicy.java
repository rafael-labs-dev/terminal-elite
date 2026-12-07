package com.terminal.elite.debian.update;

/** Permission and verified-download routing. The executor independently guards the APK and package transactions. */
public final class UpdateFlowPolicy {
    private UpdateFlowPolicy(){}
    public enum Step { UNAVAILABLE, REQUEST_PERMISSION, DOWNLOAD, SUBMIT }
    public static boolean keepOpen(boolean downloading,boolean verified,boolean installing){return downloading||verified||installing;}
    public static Step next(boolean available,boolean verified,boolean eligible,boolean allowed){
        if(!eligible||available==verified)return Step.UNAVAILABLE;
        if(!allowed)return Step.REQUEST_PERMISSION;
        return verified?Step.SUBMIT:Step.DOWNLOAD;
    }
}
