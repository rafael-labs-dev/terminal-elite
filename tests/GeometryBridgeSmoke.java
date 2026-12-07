package com.terminal.elite.engine;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class GeometryBridgeSmoke {
    private static void check(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }
    private static void await(BooleanSupplier condition,String message) throws InterruptedException {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!condition.getAsBoolean() && System.nanoTime()<end)Thread.sleep(5);
        check(condition.getAsBoolean(),message);
    }
    private static boolean status(SessionController s,long revision,SessionController.Geometry.Status wanted) {
        SessionController.Frame f=s.frame();
        return f!=null && f.geometry().requestedRevision()==revision && f.geometry().status()==wanted;
    }
    public static void main(String[] args) throws Exception {
        String command="stty -echo; printf 'ABCDEFGHIJKLMNOPQRSTUVWXYZ\\r'; read x; printf '\\n'; read x";
        String[] env={"PATH=/usr/bin:/bin"};
        try(SessionController s=new SessionController("/bin/sh",new String[]{"sh","-c",command},env,"/",8,44)) {
            await(()->s.frame()!=null && s.frame().geometry().outputBytes()>=27,"PTY did not emit CR");
            check(s.resize(2,10),"first request");
            await(()->status(s,1,SessionController.Geometry.Status.PENDING),"pending revision");
            SessionController.Frame before=s.frame();
            check(before.rows()==8 && before.columns()==44 && before.geometry().appliedRevision()==0 &&
                before.geometry().waitReason()==SessionController.Geometry.Wait.CURSOR,"pending frame drifted");
            check(s.resize(8,44),"same-size request");
            await(()->status(s,2,SessionController.Geometry.Status.APPLIED),"same-size acknowledgement");
            check(s.resize(2,14) && s.resize(2,10),"latest geometry");
            check(s.requestedGeometryRevision()==4,"queue identity");
            await(()->status(s,4,SessionController.Geometry.Status.PENDING),"latest pending revision");
            check(s.send(new byte[]{'\n'}),"release process");
            await(()->status(s,4,SessionController.Geometry.Status.APPLIED),"commit acknowledgement");
            SessionController.Frame f=s.frame();
            check(f.rows()==2 && f.columns()==10 && f.geometry().appliedRevision()==4 &&
                f.geometry().appliedAtOutputByte()>before.geometry().outputBytes(),"commit ordering");
            check(before.rows()==8 && before.geometry().status()==SessionController.Geometry.Status.PENDING,"mutable frame");
        }
        try(SessionController s=new SessionController("/bin/sh",new String[]{"sh","-c",
                "stty -echo; printf 'ABCDEFGHIJKLMNOPQRSTUVWXYZ\\r'; read x"},env,"/",8,44)) {
            await(()->s.frame()!=null && s.frame().geometry().outputBytes()>=27,"PTY did not emit CR");
            check(s.resize(2,10),"request before EOF");
            await(()->status(s,1,SessionController.Geometry.Status.PENDING),"expected pending before EOF");
            check(s.send(new byte[]{'\n'}),"exit guest");
            check(s.awaitTermination(5000),"guest exit");
            check(status(s,1,SessionController.Geometry.Status.CANCELLED),"EOF cancellation");
            check(s.frame().rows()==8 && s.frame().geometry().appliedRevision()==0,"EOF changed committed grid");
        }
        System.out.println("GEOMETRY_JNI_ORDER_AND_EOF_OK");
    }
}
