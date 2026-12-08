package com.terminal.elite.engine;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class RegistrySmoke {
    private static final String[] ENV = {"PATH=/usr/bin:/bin","TERM=xterm"};
    private static final String[] ARGS = {"sh","-c",
        "IFS= read -r line; printf '\\033[2J\\033[H%s' \"$line\""};
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static void rejected(Runnable work) {
        try { work.run(); throw new AssertionError("expected rejection"); }
        catch (IllegalStateException expected) { }
    }
    private static SessionRegistry.Entry create(SessionRegistry r, String name) {
        return r.create(name,"/bin/sh",ARGS,ENV,"/",4,40);
    }
    private static void waitFrame(SessionController s) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (s.frame() == null && System.nanoTime() < deadline) {
            if (s.state() == SessionController.State.FAILED) throw new AssertionError(s.failure());
            Thread.sleep(5);
        }
        check(s.frame() != null,"initial frame");
    }
    private static void realSessions() throws Exception {
        SessionRegistry r = new SessionRegistry(3);
        SessionController a = null, b = null, c = null, d = null;
        try {
            check(r.selected() == null && r.selectedId() == SessionRegistry.NO_SELECTION,"initial selection");
            SessionRegistry.Entry one = create(r,"One"); a = one.controller();
            SessionRegistry.Entry two = create(r,"Two"); b = two.controller();
            SessionRegistry.Entry three = create(r,"Three"); c = three.controller();
            waitFrame(a); waitFrame(b); waitFrame(c);
            check(one.id() < two.id() && two.id() < three.id(),"monotonic identities");
            check(r.selectedId() == three.id() && r.occupiedSlots() == 3,"auto selection and bound");
            rejected(() -> create(r,"overflow"));
            List<SessionRegistry.Entry> original = r.entries();
            check(r.rename(two.id()," Renamed ") && r.get(two.id()).name().equals("Renamed"),"rename");
            check(original.get(1).name().equals("Two"),"immutable metadata snapshot");
            try { original.clear(); throw new AssertionError("mutable list"); }
            catch (UnsupportedOperationException expected) { }
            check(!r.select(-1) && !r.rename(-1,"Missing") && !r.remove(-1),"unknown IDs");
            // Simulate detach, selection change and a new UI borrowing the same controller.
            check(r.select(one.id()),"select one");
            SessionController firstView = r.selected().controller();
            check(r.select(two.id()),"select two");
            check(r.selected().controller() == b && r.select(one.id()),"switch back");
            SessionController recreatedView = r.selected().controller();
            check(firstView == recreatedView && recreatedView == a,"same controller across bindings");
            check(a.send("alpha\n".getBytes(StandardCharsets.UTF_8)),"a input");
            check(b.send("beta\n".getBytes(StandardCharsets.UTF_8)),"b input");
            check(a.awaitTermination(5000) && b.awaitTermination(5000),"natural exit");
            check(a.state()==SessionController.State.EXITED && b.state()==SessionController.State.EXITED,"exit states");
            check(a.frame().codepoint(0,0)=='a' && b.frame().codepoint(0,0)=='b',"isolated screens");
            check(r.remove(one.id()) && r.selectedId()==two.id(),"remove selected chooses next");
            check(a.state()==SessionController.State.CLOSED && a.frame()==null && a.historyFrame()==null,
                "remove naturally exited session releases snapshots");
            check(r.remove(three.id()) && r.selectedId()==two.id(),"remove background preserves selection");
            check(c.awaitTermination(5000) && c.state()==SessionController.State.CLOSED,"background closed");
            check(r.occupiedSlots()==1 && r.activeWorkers()==0,"retirement reaped; exited view does not keep service alive");
            SessionRegistry.Entry four=create(r,"Four"); d=four.controller();
            check(four.id()>three.id() && r.get(one.id())==null,"no reused IDs");
            check(r.remove(four.id()) && r.selectedId()==two.id(),"remove tail selects previous");
            r.close(); r.close();
            check(r.isClosed() && r.entries().isEmpty() && r.selected()==null,"owner closed");
            rejected(() -> create(r,"after close"));
            check(d.awaitTermination(5000) && r.occupiedSlots()==0,"all retired resources released");
        } finally {
            r.close();
            for (SessionController s : new SessionController[]{a,b,c,d})
                if(s!=null) { s.close(); s.awaitTermination(5000); }
        }
    }
    private static void retiringCapacity() throws Exception {
        SessionRegistry r=new SessionRegistry(1);
        CountDownLatch entered=new CountDownLatch(1), release=new CountDownLatch(1);
        SessionController s=null;
        try {
            SessionRegistry.Entry entry=r.create("blocked",() -> {
                entered.countDown();
                try { if(!release.await(5,TimeUnit.SECONDS)) throw new java.io.IOException("timeout"); }
                catch(InterruptedException e) { throw new java.io.IOException(e); }
                throw new java.io.IOException("expected fixture failure");
            },1,1);
            s=entry.controller();
            check(entered.await(2,TimeUnit.SECONDS),"worker entered");
            check(r.remove(entry.id()) && r.selected()==null && r.occupiedSlots()==1,"closing slot retained");
            rejected(() -> create(r,"cannot overlap retiring worker"));
            release.countDown();
            check(s.awaitTermination(5000) && r.occupiedSlots()==0,"slot released after worker exit");
            SessionController replacement=create(r,"replacement").controller();
            r.close();
            check(replacement.awaitTermination(5000) && r.occupiedSlots()==0,"close replacement");
        } finally { release.countDown(); r.close(); if(s!=null) s.awaitTermination(5000); }
    }
    private static void concurrentRegistry() throws Exception {
        SessionRegistry r=new SessionRegistry();
        CountDownLatch start=new CountDownLatch(1);
        AtomicInteger rejected=new AtomicInteger();
        AtomicReference<Throwable> failure=new AtomicReference<>();
        List<Thread> threads=new ArrayList<>();
        List<SessionRegistry.Entry> created=java.util.Collections.synchronizedList(new ArrayList<>());
        try {
            for(int i=0;i<12;i++) {
                final int n=i;
                Thread t=new Thread(()->{
                    try {
                        start.await();
                        SessionRegistry.Entry e=create(r,"Concurrent "+n);
                        created.add(e);
                    } catch(IllegalStateException full) { rejected.incrementAndGet(); }
                    catch(Throwable t1) { failure.compareAndSet(null,t1); }
                });
                threads.add(t);t.start();
            }
            start.countDown();
            for(Thread t:threads) {t.join(5000);check(!t.isAlive(),"creation thread ended");}
            check(failure.get()==null && created.size()==8 && rejected.get()==4,"atomic capacity");
            HashSet<Long> ids=new HashSet<>();
            for(SessionRegistry.Entry e:created) {waitFrame(e.controller());ids.add(e.id());}
            check(ids.size()==8 && r.activeWorkers()==8 && r.occupiedSlots()==8,"eight distinct live owners");
            threads.clear();
            for(SessionRegistry.Entry e:created) {
                Thread t=new Thread(()->{
                    try {
                        check(r.rename(e.id(),"Renamed "+e.id()),"concurrent rename");
                        check(r.select(e.id()),"concurrent select");
                        check(r.remove(e.id()),"concurrent remove");
                    } catch(Throwable error) {failure.compareAndSet(null,error);}
                });
                threads.add(t);t.start();
            }
            for(Thread t:threads) {t.join(5000);check(!t.isAlive(),"mutation thread ended");}
            check(failure.get()==null && r.entries().isEmpty() && r.selected()==null,"concurrent removal coherent");
            for(SessionRegistry.Entry e:created) {
                SessionController c=e.controller();
                check(c.awaitTermination(5000) && c.state()==SessionController.State.CLOSED &&
                    c.frame()==null && c.historyFrame()==null,"released concurrent owner");
            }
            check(r.occupiedSlots()==0 && r.activeWorkers()==0,"all slots returned");
            try {r.create("invalid","/bin/sh",ARGS,ENV,"/",0,40);throw new AssertionError("bad dimensions");}
            catch(IllegalArgumentException expected) {}
            check(r.occupiedSlots()==0,"creation rollback");
            SessionRegistry.Entry replacement=create(r,"Replacement");
            check(replacement.id()>8,"monotonic replacement");
            r.close();
            check(replacement.controller().awaitTermination(5000) && r.activeWorkers()==0,"replacement closed");
        } finally {
            start.countDown();r.close();
            for(Thread t:threads) t.join(5000);
            for(SessionRegistry.Entry e:created) e.controller().awaitTermination(5000);
        }
        System.out.println("Registry concurrency: 12 create contenders, 8 owners, 4 rejected, rename/select/remove, rollback and zero active workers.");
    }
    private static SessionRegistry.Entry numbered(SessionRegistry r) {
        return r.createNumbered("/bin/sh",ARGS,ENV,"/",4,40);
    }
    private static void numberedSessions() throws Exception {
        SessionRegistry r = new SessionRegistry();
        List<SessionController> controllers = new ArrayList<>();
        try {
            SessionRegistry.Entry a=numbered(r), b=numbered(r), c=numbered(r);
            for(SessionRegistry.Entry e : new SessionRegistry.Entry[]{a,b,c}) controllers.add(e.controller());
            check(a.name().equals("Sessão 1") && b.name().equals("Sessão 2") && c.name().equals("Sessão 3"),"initial numbers");
            check(r.remove(b.id()) && b.controller().awaitTermination(5000),"close middle session");
            SessionRegistry.Entry d=numbered(r); controllers.add(d.controller());
            check(d.name().equals("Sessão 2") && d.id()>c.id() && r.get(b.id())==null,"reuse label, never ID");
            check(r.get(a.id()).controller()==a.controller() && r.get(c.id()).name().equals("Sessão 3"),"existing sessions unchanged");
            check(r.rename(d.id(),"Trabalho"),"custom rename");
            SessionRegistry.Entry e=numbered(r); controllers.add(e.controller());
            check(e.name().equals("Sessão 2") && r.get(d.id()).name().equals("Trabalho"),"custom name frees number");
            check(r.rename(d.id(),"Sessão 4"),"explicit numbered name");
            SessionRegistry.Entry f=numbered(r); controllers.add(f.controller());
            check(f.name().equals("Sessão 5"),"avoid collision with manually numbered name");
            check(r.remove(a.id()) && a.controller().awaitTermination(5000),"close first session");
            SessionRegistry.Entry g=numbered(r); controllers.add(g.controller());
            check(g.name().equals("Sessão 1") && g.id()>f.id(),"reuse first label");
        } finally {
            r.close();
            for(SessionController c : controllers) {c.close();c.awaitTermination(5000);}
        }
        System.out.println("Registry numbered names: lowest free label, stable IDs, custom names and gap reuse passed.");
    }
    private static void eightIsolatedSessions() throws Exception {
        SessionRegistry r=new SessionRegistry();
        List<SessionRegistry.Entry> entries=new ArrayList<>();
        try {
            for(int i=0;i<SessionRegistry.MAX_SESSIONS;i++){
                String[] args={"sh","-c","IFS= read -r line; printf '\\033[2J\\033[H%s' \"$line\"; exit "+(i==3?17:0)};
                entries.add(r.create("Isolation "+i,"/bin/sh",args,ENV,"/",4,40));
            }
            for(SessionRegistry.Entry e:entries)waitFrame(e.controller());
            check(r.activeWorkers()==8&&r.occupiedSlots()==8,"eight native PTYs");
            rejected(()->create(r,"overflow"));
            for(int i=0;i<entries.size();i++){
                SessionRegistry.Entry e=entries.get(i);
                check(r.select(e.id())&&r.selected().controller()==e.controller(),"selection identity");
                check(r.rename(e.id(),"Isolated "+i),"rename retains controller");
                char marker=(char)('A'+i);
                check(e.controller().send((marker+"\n").getBytes(StandardCharsets.UTF_8)),"isolated input");
                check(e.controller().awaitTermination(5000),"isolated process exits");
                check(Integer.valueOf(i==3?17:0).equals(e.controller().exitCode()),"independent exit code");
                check(e.controller().frame().codepoint(0,0)==marker,"unique isolated output");
                for(int j=i+1;j<entries.size();j++)
                    check(!entries.get(j).controller().isTerminated(),"other PTYs remain active");
                check(r.activeWorkers()==7-i&&r.occupiedSlots()==8,"completed output retains slot");
            }
            rejected(()->create(r,"completed slots retained"));
            SessionRegistry.Entry failed=entries.get(3);
            check(r.get(failed.id())!=null&&failed.controller().frame().codepoint(0,0)=='D',"failed output retained");
            check(r.remove(failed.id()),"explicit closure of retained failure");
            check(r.occupiedSlots()==7,"explicit closure releases completed slot");
            SessionRegistry.Entry fresh=create(r,"Fresh");
            entries.add(fresh);
            waitFrame(fresh.controller());
            check(r.activeWorkers()==1&&r.occupiedSlots()==8&&fresh.id()>failed.id(),"replacement without evicting other sessions");
            for(int i=0;i<8;i++)if(i!=3)check(r.get(entries.get(i).id())!=null,"retained other session");
        }finally{
            r.close();
            for(SessionRegistry.Entry e:entries)check(e.controller().awaitTermination(5000),"worker terminated");
            check(r.occupiedSlots()==0&&r.activeWorkers()==0,"all resources released");
        }
        System.out.println("ELITE_EIGHT_PTY_ISOLATION_OK 8 retained-output nonzero-exit explicit-close replacement");
    }
    public static void main(String[] args) throws Exception {
        realSessions(); retiringCapacity(); concurrentRegistry(); numberedSessions(); eightIsolatedSessions();
        System.out.println("Registry: stable IDs, selection, rename, bounded live/retiring capacity, borrowed controller, isolated PTYs and explicit closure passed.");
    }
}
