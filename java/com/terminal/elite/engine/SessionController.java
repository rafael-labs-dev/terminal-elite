package com.terminal.elite.engine;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Objects;

/**
 * Single-worker owner of a terminal session. UI consumers read immutable frame
 * copies, enqueue input and request dimensions without blocking on native I/O.
 * Closing is asynchronous; awaitTermination is for non-UI callers only.
 */
public final class SessionController implements AutoCloseable {
    public enum State { STARTING, RUNNING, DRAINING, EXITED, FAILED, CLOSED }
    public static final int INPUT_CAPACITY = 65536;
    private static final int WRITE_CHUNK = 4096;
    private static final int POLL_MS = 20;
    private static final long FRAME_INTERVAL_NS = 33333333L;
    private final Object lock = new Object();
    private static final class PendingInput {
        final byte[] bytes;
        final boolean paste,bracketRequired;
        // A paste reserves its framed length until its first successful write.
        // Once any bytes are sent, freeze the wire form until this item ends.
        byte[] wire;
        PendingInput(byte[] bytes,boolean paste,boolean bracketRequired) {
            this.bytes=bytes; this.paste=paste; this.bracketRequired=bracketRequired;
        }
    }
    private final ArrayDeque<PendingInput> input = new ArrayDeque<>();
    private volatile long rejectedPastes;
    private int queuedBytes, headOffset;
    private int requestedRows, requestedColumns;
    private long requestedGeometryRevision;
    private boolean resizePending, closeRequested, historyLimitPending;
    private int requestedHistoryLines=NativeSession.HISTORY_DEFAULT_LINES;
    private volatile State state = State.STARTING;
    private volatile Frame frame;
    private volatile HistoryFrame history;
    private long historyRequest;
    private volatile Integer exitCode;
    private volatile String failure;
    private final Thread worker;

    /** Outcome of the latest request consumed by the native worker. The frame
     * itself carries the actual confirmed dimensions. Revisions are local to
     * this controller and can skip superseded requests. */
    public static final class Geometry {
        public enum Status { INITIAL, PENDING, APPLIED, REJECTED, CANCELLED }
        public enum Wait { READY, FOOTER_PREFIX, FOOTER, CURSOR }
        private static final Status[] STATUSES=Status.values();
        private static final Wait[] WAITS=Wait.values();
        private final long[] fields;
        private Geometry(long[] fields,int rows,int columns) {
            if(fields.length!=10 || fields[0]!=1 || fields[1]<fields[2] || fields[2]<0 ||
               fields[5]<0 || fields[5]>=STATUSES.length || fields[6]<0 || fields[6]>=WAITS.length ||
               fields[8]<fields[9] || fields[9]<0 ||
               (fields[1]==0 ? fields[3]!=0 || fields[4]!=0 || fields[5]!=0 :
                   fields[3]<1 || fields[3]>512 || fields[4]<1 || fields[4]>512 || fields[5]==0) ||
               (fields[5]==Status.APPLIED.ordinal() &&
                   (fields[1]!=fields[2] || fields[3]!=rows || fields[4]!=columns)) ||
               (fields[5]!=Status.PENDING.ordinal() && fields[6]!=Wait.READY.ordinal()) ||
               (fields[5]==Status.REJECTED.ordinal() ? fields[7]<=0 : fields[7]!=0))
                throw new IllegalStateException("Invalid geometry snapshot");
            this.fields=fields;
        }
        public long requestedRevision() { return fields[1]; }
        public long appliedRevision() { return fields[2]; }
        public int requestedRows() { return (int)fields[3]; }
        public int requestedColumns() { return (int)fields[4]; }
        public Status status() { return STATUSES[(int)fields[5]]; }
        public Wait waitReason() { return WAITS[(int)fields[6]]; }
        public int errorNumber() { return (int)fields[7]; }
        public long outputBytes() { return fields[8]; }
        public long appliedAtOutputByte() { return fields[9]; }
    }

    /** A frame does not expose the underlying mutable array. */
    public static final class Frame {
        private final int[] cells;
        private final long revision, historyInfo;
        private final int inputModes;
        private final Geometry geometry;
        private Frame(int[] cells, long revision, long historyInfo,int inputModes,long[] geometry) {
            if(cells==null || cells.length<5 || cells[0]<1 || cells[0]>512 ||
               cells[1]<1 || cells[1]>512 ||
               cells[2]<0 || cells[2]>=cells[0] || cells[3]<0 || cells[3]>=cells[1] ||
               (cells[4]!=0 && cells[4]!=1) || (int)historyInfo<0 || (int)historyInfo>NativeSession.HISTORY_LINE_LIMIT ||
               (inputModes & ~7)!=0 ||
               cells.length!=5+cells[0]*cells[1]*NativeSession.CELL_FIELDS+cells[0])
                throw new IllegalStateException("Invalid screen snapshot");
            this.cells = cells;
            this.revision = revision;
            this.historyInfo = historyInfo;
            this.inputModes=inputModes;
            this.geometry=geometry==null?null:new Geometry(geometry,cells[0],cells[1]);
        }
        public int rows() { return cells[0]; }
        public int columns() { return cells[1]; }
        public int cursorRow() { return cells[2]; }
        public int cursorColumn() { return cells[3]; }
        public boolean cursorVisible() { return cells[4] != 0; }
        public long revision() { return revision; }
        public Geometry geometry() { return geometry; }
        public boolean applicationCursor() { return (inputModes&NativeSession.MODE_CURSOR)!=0; }
        public boolean applicationKeypad() { return (inputModes&NativeSession.MODE_KEYPAD)!=0; }
        public boolean bracketedPaste() { return (inputModes&NativeSession.MODE_PASTE)!=0; }
        public int historyRows() { return (int)historyInfo; }
        /** A frozen viewport is invalidated by buffer transition, clear or resize. */
        public boolean compatible(Frame current) {
            return current!=null && current.rows()==rows() && current.columns()==columns() &&
                (current.historyInfo >>> 32)==(historyInfo >>> 32);
        }
        public int[] copyCells() { return cells.clone(); }
        private int offset(int row, int column) {
            if (row < 0 || column < 0 || row >= rows() || column >= columns())
                throw new IndexOutOfBoundsException("Terminal cell");
            return 5 + (row * columns() + column) * NativeSession.CELL_FIELDS;
        }
        public int codepoint(int row, int column) { return cells[offset(row,column)]; }
        public int foreground(int row, int column) { return cells[offset(row,column)+1]; }
        public int background(int row, int column) { return cells[offset(row,column)+2]; }
        public int width(int row,int column) { return cells[offset(row,column)+3]; }
        public int attributes(int row,int column) { return cells[offset(row,column)+NativeSession.CELL_FIELDS-1]; }
        public int rowInfo(int row) {
            if(row<0 || row>=rows()) throw new IndexOutOfBoundsException("Row");
            return cells[5+rows()*columns()*NativeSession.CELL_FIELDS+row];
        }
        public int mark(int row,int column,int index) {
            if(index<0 || index>=NativeSession.MARK_LIMIT) throw new IndexOutOfBoundsException("Mark");
            return cells[offset(row,column)+4+index];
        }
    }

    /** Frozen, bounded history plus its matching live frame. All arrays are
     * worker-owned; UI reads immutable cells without any native I/O. */
    public static final class HistoryFrame {
        private final Frame live;
        private final int[] historyCells;
        private final long request;
        private HistoryFrame(Frame live, int[] cells, long request) {
            this.live = live;
            this.historyCells = cells == null ? new int[]{0,live.columns()} : cells;
            this.request = request;
            if(historyCells.length < 2) throw new IllegalStateException("Missing history header");
            int n = historyCells[0];
            if (n < 0 || n > NativeSession.HISTORY_LINE_LIMIT || historyCells[1] != live.columns() ||
                historyCells.length != 2 + n*live.columns()*NativeSession.CELL_FIELDS+n || n != live.historyRows())
                throw new IllegalStateException("Invalid history snapshot");
        }
        public long request() { return request; }
        long liveRevision() { return live.revision(); }
        public int rows() { return live.rows(); }
        public int columns() { return live.columns(); }
        public int historyRows() { return historyCells[0]; }
        public boolean compatible(Frame current) {
            return current != null && current.columns() == columns() &&
                current.rows() == rows() && (current.historyInfo >>> 32) == (live.historyInfo >>> 32);
        }
        private int cell(int back, int row, int col, int part) {
            if(back < 0 || back > historyRows() || row < 0 || row >= rows() ||
               col < 0 || col >= columns()) throw new IndexOutOfBoundsException("History cell");
            int index = historyRows() - back + row;
            if(index < historyRows()) return historyCells[2 + (index*columns()+col)*NativeSession.CELL_FIELDS + part];
            return live.cells[live.offset(index-historyRows(),col)+part];
        }
        public int codepoint(int back,int row,int col) { return cell(back,row,col,0); }
        public int foreground(int back,int row,int col) { return cell(back,row,col,1); }
        public int background(int back,int row,int col) { return cell(back,row,col,2); }
        public int width(int back,int row,int col) { return cell(back,row,col,3); }
        public int attributes(int back,int row,int col) { return cell(back,row,col,NativeSession.CELL_FIELDS-1); }
        public int rowInfo(int back,int row) {
            if(back<0 || back>historyRows() || row<0 || row>=rows())
                throw new IndexOutOfBoundsException("History row");
            int index=historyRows()-back+row;
            if(index<historyRows()) return historyCells[2+historyRows()*columns()*NativeSession.CELL_FIELDS+index];
            return live.rowInfo(index-historyRows());
        }
        public int mark(int back,int row,int col,int index) {
            if(index<0 || index>=NativeSession.MARK_LIMIT) throw new IndexOutOfBoundsException("Mark");
            return cell(back,row,col,4+index);
        }
    }

    // Package-private driver boundary permits deterministic partial-write tests.
    interface Driver extends AutoCloseable {
        int poll(int timeout) throws IOException;
        int write(byte[] bytes) throws IOException;
        void resize(int rows, int columns) throws IOException;
        default void resize(long revision,int rows,int columns) throws IOException { resize(rows,columns); }
        default long[] geometry() { return null; }
        int[] snapshot();
        default boolean applicationCursor() { return false; }
        default int inputModes() { return applicationCursor()?NativeSession.MODE_CURSOR:0; }
        default void setHistoryLines(int lines) {}
        default long historyInfo() { return 0; }
        default int[] historySnapshot() { return null; }
        int exitCode() throws IOException;
        void close();
    }
    interface Factory { Driver open() throws IOException; }

    private static Factory factory(String executable, String[] argv, String[] environment,
                                   String directory, int rows, int columns) {
        Objects.requireNonNull(executable);
        Objects.requireNonNull(directory);
        final String[] args = Objects.requireNonNull(argv).clone();
        final String[] env = Objects.requireNonNull(environment).clone();
        return () -> {
            class NativeDriver implements Driver {
                private NativeSession s;
                NativeDriver() throws IOException { s=NativeSession.open(executable,args,env,directory,rows,columns); }
                public int poll(int timeout) throws IOException { return s.poll(timeout); }
                public int write(byte[] bytes) throws IOException { return s.write(bytes); }
                public void resize(int r,int c) throws IOException { s.resize(r,c); }
                public void resize(long revision,int r,int c) throws IOException { s.requestResize(revision,r,c); }
                public long[] geometry() { return s.geometry(); }
                public int[] snapshot() { return s.snapshot(); }
                public boolean applicationCursor() { return s.applicationCursor(); }
                public int inputModes() { return s.inputModes(); }
                public void setHistoryLines(int lines){s.setHistoryLines(lines);}
                public long historyInfo() { return s.historyInfo(); }
                public int[] historySnapshot() { return s.historySnapshot(); }
                public int exitCode() throws IOException { return s.exitCode(); }
                public void close() { s.close(); }
            }
            return new NativeDriver();
        };
    }
    public SessionController(String executable, String[] argv, String[] environment,
                             String directory, int rows, int columns) {
        this(factory(executable,argv,environment,directory,rows,columns),rows,columns);
    }
    SessionController(Factory factory, int rows, int columns) {
        dimensions(rows,columns);
        requestedRows = rows;
        requestedColumns = columns;
        worker = new Thread(() -> run(factory), "Elite-session");
        worker.setDaemon(true);
        worker.start();
    }
    private static void dimensions(int r,int c) {
        if(r < 1 || c < 1 || r > 512 || c > 512)
            throw new IllegalArgumentException("Invalid dimensions");
    }
    public State state() { return state; }
    public Frame frame() { return frame; }
    public HistoryFrame historyFrame() { return history; }
    /** Request a coherent capture on the worker; never block the UI.
     * Once exited, the final capture remains available. */
    public long requestHistory() {
        synchronized(lock) {
            if(closeRequested || state == State.CLOSED || state == State.FAILED) return 0;
            if(state == State.EXITED) return history == null ? 0 : Math.max(1,history.request());
            long request = ++historyRequest;
            lock.notifyAll();
            return request;
        }
    }
    public Integer exitCode() { return exitCode; }
    public String failure() { return failure; }
    public int queuedBytes() { synchronized(lock) { return queuedBytes; } }
    private boolean accepting() {
        return !closeRequested && (state == State.STARTING || state == State.RUNNING);
    }
    /** All-or-nothing enqueue; false means retry or session unavailable. */
    public boolean send(byte[] bytes) { return enqueue(bytes,false,false); }
    public long rejectedPastes() { return rejectedPastes; }
    public boolean sendPaste(CharSequence value) {
        Frame f=frame;
        boolean bracketed=f!=null && f.bracketedPaste();
        byte[] framed=TerminalInput.paste(value,true);
        boolean required=false;
        for(byte ch:framed) if(ch==10 || ch==9){required=true;break;}
        if(required && !bracketed) throw new TerminalInput.PasteException(TerminalInput.PasteError.MODE_UNAVAILABLE);
        return enqueue(framed,true,required);
    }
    private boolean enqueue(byte[] bytes,boolean paste,boolean bracketRequired) {
        Objects.requireNonNull(bytes);
        synchronized(lock) {
            if(!accepting() || bytes.length > INPUT_CAPACITY - queuedBytes) return false;
            if(bytes.length != 0) {
                input.addLast(new PendingInput(bytes.clone(),paste,bracketRequired));
                queuedBytes += bytes.length;
                lock.notifyAll();
            }
            return true;
        }
    }
    public boolean setHistoryLines(int lines){
        if(lines<NativeSession.HISTORY_MIN_LINES||lines>NativeSession.HISTORY_LINE_LIMIT)
            throw new IllegalArgumentException("History lines");
        synchronized(lock){
            if(!accepting())return false;
            if(requestedHistoryLines!=lines){
                requestedHistoryLines=lines;historyLimitPending=true;lock.notifyAll();
            }
            return true;
        }
    }
    public boolean resize(int rows,int columns) {
        dimensions(rows,columns);
        synchronized(lock) {
            if(!accepting()) return false;
            requestedGeometryRevision++;
            requestedRows = rows;
            requestedColumns = columns;
            resizePending = true;
            lock.notifyAll();
            return true;
        }
    }
    /** Latest request accepted by the Java queue, including a request
     * not yet present in the native frame. */
    public long requestedGeometryRevision() {
        synchronized(lock) { return requestedGeometryRevision; }
    }

    @Override public void close() {
        synchronized(lock) {
            closeRequested = true;
            history = null;
            frame = null;
            resizePending = false;
            // A naturally finished worker cannot run its finally block again.
            if(state==State.EXITED || state==State.FAILED) state=State.CLOSED;
            input.clear();
            queuedBytes = headOffset = 0;
            lock.notifyAll();
        }
    }
    /** True only after the owning worker has actually stopped. */
    public boolean isTerminated() { return !worker.isAlive(); }
    public boolean awaitTermination(long timeoutMillis) throws InterruptedException {
        if(timeoutMillis < 0) throw new IllegalArgumentException("Negative timeout");
        if(Thread.currentThread() == worker) throw new IllegalStateException("Worker cannot join itself");
        if(timeoutMillis != 0) worker.join(timeoutMillis);
        return !worker.isAlive();
    }
    private void publish(Driver d) {
        int[] cells = d.snapshot();
        Frame previous = frame;
        Frame next = new Frame(cells,previous == null ? 1 : previous.revision() + 1,d.historyInfo(),d.inputModes(),d.geometry());
        synchronized(lock) {
            if(closeRequested) return;
            frame = next;
            HistoryFrame old = history;
            if(old != null && !old.compatible(next)) history = null;
        }
    }
    private void run(Factory factory) {
        try {
            synchronized(lock) { if(closeRequested) return; }
            try(Driver d = factory.open()) {
                synchronized(lock) {
                    if(closeRequested) return;
                    state = State.RUNNING;
                }
                publish(d);
                long lastFrame = System.nanoTime();
                boolean dirty = false, eof = false, finalHistory = false;
                long captured = 0;
                for (;;) {
                    byte[] chunk = null, wire = null;
                    int r = 0,c = 0,historyLines=0;
                    long geometryRevision=0;
                    synchronized(lock) {
                        if(closeRequested) break;
                        if(!eof && historyLimitPending){historyLines=requestedHistoryLines;historyLimitPending=false;}
                        if(!eof && resizePending) {
                            r = requestedRows; c = requestedColumns;
                            geometryRevision=requestedGeometryRevision;
                            resizePending = false;
                        }
                        if(!eof && !input.isEmpty()) {
                            PendingInput first = input.peekFirst();
                            boolean bracketed=first.paste&&first.wire==null&&(d.inputModes()&NativeSession.MODE_PASTE)!=0;
                            if(first.wire==null && first.bracketRequired && !bracketed) {
                                queuedBytes-=first.bytes.length;
                                input.removeFirst();
                                rejectedPastes++;
                            } else {
                                wire=first.wire;
                                if(wire==null) wire=first.paste&&!bracketed
                                    ? Arrays.copyOfRange(first.bytes,6,first.bytes.length-6) : first.bytes;
                                chunk=Arrays.copyOfRange(wire,headOffset,
                                    Math.min(wire.length,headOffset+WRITE_CHUNK));
                            }
                        }
                    }
                    if(historyLines!=0){d.setHistoryLines(historyLines);dirty=true;}
                    if(r != 0) {
                        d.resize(geometryRevision,r,c);
                        dirty = true;
                    }
                    if(chunk != null) {
                        int count = d.write(chunk);
                        if(count < 0 || count > chunk.length) throw new IOException("Invalid native write count");
                        synchronized(lock) {
                            if(closeRequested) break;
                            if(count > 0) {
                                PendingInput first=input.peekFirst();
                                if(first.wire==null){
                                    first.wire=wire;
                                    queuedBytes-=first.bytes.length-wire.length;
                                }
                                queuedBytes -= count;
                                headOffset += count;
                                if(headOffset == first.wire.length) {
                                    input.removeFirst(); headOffset = 0;
                                }
                            }
                        }
                    }
                    if(!eof) {
                        int event = d.poll(POLL_MS);
                        if(event == NativeSession.OUTPUT) dirty = true;
                        else if(event == NativeSession.EOF) {
                            eof = true; dirty = true;
                            synchronized(lock) {
                                state = State.DRAINING;
                                input.clear(); queuedBytes = headOffset = 0;
                                resizePending = false;
                            }
                        } else if(event != NativeSession.IDLE) {
                            throw new IOException("Invalid native poll event");
                        }
                    }
                    long now = System.nanoTime();
                    if(dirty && (eof || now - lastFrame >= FRAME_INTERVAL_NS)) {
                        publish(d);
                        dirty = false; lastFrame = now;
                    }
                    long wanted;
                    synchronized(lock) { wanted = historyRequest; }
                    if(wanted != captured || (eof && !finalHistory)) {
                        if(dirty) { publish(d); dirty = false; lastFrame = now; }
                        Frame base=frame;
                        if(base==null) {
                            synchronized(lock) { if(closeRequested) break; }
                            throw new IllegalStateException("Missing history base frame");
                        }
                        HistoryFrame copy = new HistoryFrame(base,d.historySnapshot(),wanted);
                        synchronized(lock) {
                            if(!closeRequested) history = copy;
                        }
                        captured = wanted;
                        if(eof) finalHistory = true;
                    }
                    if(eof) {
                        int result = d.exitCode();
                        if(result != -1) {
                            exitCode = result;
                            break;
                        }
                        synchronized(lock) {
                            if(!closeRequested) lock.wait(POLL_MS);
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException | LinkageError error) {
            failure = error.getClass().getSimpleName() + ": " + error.getMessage();
        } catch (OutOfMemoryError error) {
            failure = "Insufficient memory for terminal session";
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            failure = "Session worker interrupted";
        } finally {
            synchronized(lock) {
                input.clear(); queuedBytes = headOffset = 0;
                resizePending = false;
                state = closeRequested ? State.CLOSED :
                    failure != null || exitCode == null ? State.FAILED : State.EXITED;
                if(state != State.EXITED) { history = null; frame = null; }
                lock.notifyAll();
            }
        }
    }
}
