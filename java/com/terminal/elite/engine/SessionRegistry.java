package com.terminal.elite.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Bounded process-local owner of terminal controllers. A view borrows a controller;
 * switching or detaching a view does not close it. All mutations are serialized.
 * Removed controllers occupy capacity until their worker actually terminates.
 */
public final class SessionRegistry implements AutoCloseable {
    public static final int MAX_SESSIONS = 8;
    public static final long NO_SELECTION = 0;
    private final int limit;
    private final LinkedHashMap<Long, Entry> sessions = new LinkedHashMap<>();
    private final List<SessionController> retiring = new ArrayList<>(MAX_SESSIONS);
    private long nextId = 1, selected = NO_SELECTION;
    private boolean closed;

    /** Immutable metadata snapshot; the controller is borrowed, not transferred. */
    public static final class Entry {
        private final long id;
        private final String name;
        private final SessionController controller;
        private Entry(long id, String name, SessionController controller) {
            this.id = id; this.name = name; this.controller = controller;
        }
        public long id() { return id; }
        public String name() { return name; }
        public SessionController controller() { return controller; }
    }

    public SessionRegistry() { this(MAX_SESSIONS); }
    public SessionRegistry(int limit) {
        if (limit < 1 || limit > MAX_SESSIONS) throw new IllegalArgumentException("Invalid session limit");
        this.limit = limit;
    }

    private static String validName(String name) {
        String value = Objects.requireNonNull(name).trim();
        if (value.isEmpty() || value.length() > 80) throw new IllegalArgumentException("Invalid session name");
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) throw new IllegalArgumentException("Control in session name");
        }
        return value;
    }

    private void reap() {
        Iterator<SessionController> it = retiring.iterator();
        while (it.hasNext()) if (it.next().isTerminated()) it.remove();
    }

    private void checkCapacity() {
        if (closed) throw new IllegalStateException("Registry closed");
        reap();
        if (sessions.size() + retiring.size() >= limit)
            throw new IllegalStateException("Session limit reached");
        if (nextId == Long.MAX_VALUE) throw new IllegalStateException("Session identity exhausted");
    }

    private Entry register(String name, Supplier<SessionController> factory) {
        // Allocate the map node before starting a worker. The registry monitor
        // prevents observers from seeing this temporary reservation.
        Long key=nextId++;
        sessions.put(key,null);
        SessionController controller=null;
        try {
            controller=factory.get();
            Entry entry=new Entry(key,name,controller);
            sessions.put(key,entry);
            selected=key;
            return entry;
        } catch(RuntimeException | Error failure) {
            sessions.remove(key);
            if(controller!=null) retire(controller);
            throw failure;
        }
    }

    public synchronized Entry create(String name, String executable, String[] argv,
                                     String[] environment, String directory, int rows, int columns) {
        String label = validName(name);
        checkCapacity();
        return register(label, () -> new SessionController(executable, argv, environment, directory, rows, columns));
    }

    /** Allocate the lowest unused display number atomically with creation.
     * Controller IDs remain monotonic and are never recycled.
     */
    public synchronized Entry createNumbered(String executable, String[] argv,
                                             String[] environment, String directory, int rows, int columns) {
        checkCapacity();
        int number = 1;
        while (true) {
            String label = "Sessão " + number;
            boolean used = false;
            for (Entry entry : sessions.values()) {
                if (label.equals(entry.name())) { used = true; break; }
            }
            if (!used)
                return register(label, () -> new SessionController(executable, argv, environment, directory, rows, columns));
            number++;
        }
    }

    // Package-private deterministic driver seam; production sessions use native PTY.
    synchronized Entry create(String name, SessionController.Factory factory, int rows, int columns) {
        String label = validName(name);
        Objects.requireNonNull(factory);
        checkCapacity();
        return register(label, () -> new SessionController(factory, rows, columns));
    }

    public synchronized List<Entry> entries() {
        return Collections.unmodifiableList(new ArrayList<>(sessions.values()));
    }
    public synchronized long selectedId() { return selected; }
    public synchronized Entry selected() { return sessions.get(selected); }
    public synchronized Entry get(long id) { return sessions.get(id); }
    public synchronized boolean select(long id) {
        if (!sessions.containsKey(id)) return false;
        selected = id;
        return true;
    }
    public synchronized boolean rename(long id, String name) {
        Entry old = sessions.get(id);
        if (old == null) return false;
        sessions.put(id, new Entry(id, validName(name), old.controller()));
        return true;
    }

    /** Remove and request closure; select the next entry, or previous at the end. */
    public synchronized boolean remove(long id) {
        Entry old = sessions.get(id);
        if (old == null) return false;
        if (selected == id) {
            long previous = NO_SELECTION, next = NO_SELECTION;
            boolean found = false;
            for (long candidate : sessions.keySet()) {
                if (found) { next = candidate; break; }
                if (candidate == id) found = true;
                else previous = candidate;
            }
            selected = next == NO_SELECTION ? previous : next;
        }
        sessions.remove(id);
        retire(old.controller());
        return true;
    }

    private void retire(SessionController controller) {
        controller.close();
        if (!controller.isTerminated()) retiring.add(controller);
    }

    public synchronized int occupiedSlots() {
        reap();
        return sessions.size() + retiring.size();
    }

    /** Includes retiring workers, but not completed sessions retained for reading. */
    public synchronized int activeWorkers() {
        reap();
        int count=retiring.size();
        for(Entry entry:sessions.values()) if(!entry.controller().isTerminated()) count++;
        return count;
    }

    public synchronized boolean isClosed() { return closed; }

    /** Request asynchronous closure of all sessions, including those not selected. */
    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        for (Entry entry : sessions.values()) retire(entry.controller());
        sessions.clear();
        selected = NO_SELECTION;
        reap();
    }
}
