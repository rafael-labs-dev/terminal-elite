package com.terminal.elite.engine;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Native terminal session. Use from a worker thread; always close it. */
public final class NativeSession implements AutoCloseable {
    public static final int IDLE = 0, OUTPUT = 1, EOF = 2;
    public static final int MODE_CURSOR=1, MODE_KEYPAD=2, MODE_PASTE=4;
    public static final int MARK_LIMIT = 9, CELL_FIELDS = 5 + MARK_LIMIT;
    public static final int HISTORY_LINE_LIMIT = 8000, HISTORY_DEFAULT_LINES = 4000, HISTORY_MIN_LINES = 100;
    public static final int ROW_USED_MASK = 1023, ROW_SOFT_WRAP = 1024;
    public static final int ROW_COPY_SHIFT = 11, ROW_COPY_VALID = 1 << 21;
    static { System.loadLibrary("elite_jni"); }
    private long handle;
    private NativeSession(long handle) { this.handle = handle; }

    private static byte[] encode(String value) {
        Objects.requireNonNull(value);
        if (value.indexOf('\0') >= 0 || value.length() > 32768)
            throw new IllegalArgumentException("Invalid native string");
        try {
            ByteBuffer buffer = StandardCharsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(CharBuffer.wrap(value));
            if (buffer.remaining() > 32768)
                throw new IllegalArgumentException("Native string is too long");
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            return bytes;
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid Unicode", e);
        }
    }

    private static byte[][] encodeAll(String[] values) {
        Objects.requireNonNull(values);
        if (values.length > 256) throw new IllegalArgumentException("Too many entries");
        byte[][] result = new byte[values.length][];
        int total = 0;
        for (int i = 0; i < values.length; i++) {
            result[i] = encode(values[i]);
            total += result[i].length + 1;
            if (total > 131072) throw new IllegalArgumentException("Argument vector too large");
        }
        return result;
    }

    private static void dimensions(int rows, int columns) {
        if (rows < 1 || columns < 1 || rows > 512 || columns > 512)
            throw new IllegalArgumentException("Invalid terminal dimensions");
    }

    public static NativeSession open(String executable, String[] argv, String[] environment,
                                     String directory, int rows, int columns) throws IOException {
        dimensions(rows, columns);
        if (!Objects.requireNonNull(executable).startsWith("/") ||
            !Objects.requireNonNull(directory).startsWith("/") ||
            argv == null || argv.length == 0 || argv[0] == null || argv[0].isEmpty())
            throw new IllegalArgumentException("Absolute paths and argv[0] required");
        // Allocate the owner before creating the native resource.
        NativeSession owner = new NativeSession(0);
        owner.handle = start0(encode(executable), encodeAll(argv),
                    encodeAll(environment), encode(directory), rows, columns);
        if (owner.handle == 0) throw new IOException("Native session unavailable");
        return owner;
    }

    private long requireOpen() {
        if (handle == 0) throw new IllegalStateException("Session is closed");
        return handle;
    }

    /** Bounded waiting: repeat on a worker thread. */
    public synchronized int poll(int timeoutMillis) throws IOException {
        if (timeoutMillis < 0 || timeoutMillis > 1000)
            throw new IllegalArgumentException("Poll timeout must be 0..1000 ms");
        return poll0(requireOpen(), timeoutMillis);
    }

    /** May accept fewer bytes, including zero when the PTY is full. */
    public synchronized int write(byte[] bytes) throws IOException {
        Objects.requireNonNull(bytes);
        if (bytes.length > 65536) throw new IllegalArgumentException("Write exceeds 64 KiB");
        return write0(requireOpen(), bytes);
    }

    public synchronized void resize(int rows, int columns) throws IOException {
        dimensions(rows, columns);
        resize0(requireOpen(), rows, columns);
    }

    /** -1 while running; normal exit code or 128+signal otherwise. */
    public synchronized int exitCode() throws IOException { return exit0(requireOpen()); }

    synchronized void requestResize(long revision,int rows,int columns) throws IOException {
        requestResize1(requireOpen(),revision,rows,columns);
    }

    synchronized long[] geometry() { return geometry1(requireOpen()); }

    /** Independent snapshot: rows, columns, cursor row/column/visible, then
     * codepoint, foreground, background, width, nine optional trailing scalars and attributes per cell,
     * followed by one packed row-info integer per row. */
    public synchronized int[] snapshot() { return snapshot5(requireOpen()); }

    /** History metadata: invalidation epoch (high 32 bits), row count (low 32). */
    public synchronized int inputModes() { return inputModes0(requireOpen()); }
    public synchronized boolean applicationCursor() { return applicationCursor0(requireOpen()); }

    public synchronized void setHistoryLines(int lines){
        if(lines<HISTORY_MIN_LINES||lines>HISTORY_LINE_LIMIT)throw new IllegalArgumentException("History lines");
        setHistoryLines0(requireOpen(),lines);
    }
    public synchronized long historyInfo() { return historyInfo0(requireOpen()); }

    /** Independent history-only copy: row count, columns, then fourteen integers per cell, and one row-info integer per row.
     * The alternate screen exposes zero history rows. */
    public synchronized int[] historySnapshot() { return historySnapshot5(requireOpen()); }

    @Override public synchronized void close() {
        if (handle != 0) {
            close0(handle);
            handle = 0;
        }
    }

    private static native long start0(byte[] executable, byte[][] argv, byte[][] environment,
                                      byte[] directory, int rows, int columns) throws IOException;
    private static native int poll0(long handle, int timeoutMillis) throws IOException;
    private static native int write0(long handle, byte[] bytes) throws IOException;
    private static native void requestResize1(long handle,long revision,int rows,int columns) throws IOException;
    private static native long[] geometry1(long handle);
    private static native void resize0(long handle, int rows, int columns) throws IOException;
    private static native int exit0(long handle) throws IOException;
    private static native int inputModes0(long handle);
    private static native boolean applicationCursor0(long handle);
    private static native int[] snapshot5(long handle);
    private static native void setHistoryLines0(long handle,int lines);
    private static native long historyInfo0(long handle);
    private static native int[] historySnapshot5(long handle);
    private static native void close0(long handle);
}
