#include "elite_session.h"
#include <jni.h>
#include <errno.h>
#include <stdint.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <sys/wait.h>

static void elite_jni_throw(JNIEnv *env, const char *type, const char *message) {
    if ((*env)->ExceptionCheck(env)) return;
    jclass cls = (*env)->FindClass(env, type);
    if (cls) {
        (*env)->ThrowNew(env, cls, message);
        (*env)->DeleteLocalRef(env, cls);
    }
}
static void invalid(JNIEnv *env) {
    elite_jni_throw(env, "java/lang/IllegalArgumentException", "Invalid native argument");
}
static void memory_error(JNIEnv *env) {
    elite_jni_throw(env, "java/lang/OutOfMemoryError", "Native allocation failed");
}
static void io_error(JNIEnv *env, const char *operation, int error) {
    char message[128];
    (void)snprintf(message, sizeof(message), "%s failed (errno %d)", operation, error);
    elite_jni_throw(env, "java/io/IOException", message);
}
static char *copy_string(JNIEnv *env, jbyteArray array, size_t *length) {
    if (!array) { invalid(env); return NULL; }
    jsize n = (*env)->GetArrayLength(env, array);
    if (n > 32768) { invalid(env); return NULL; }
    char *result = malloc((size_t)n + 1);
    if (!result) { memory_error(env); return NULL; }
    (*env)->GetByteArrayRegion(env, array, 0, n, (jbyte *)result);
    if ((*env)->ExceptionCheck(env)) { free(result); return NULL; }
    if (memchr(result, 0, (size_t)n)) { free(result); invalid(env); return NULL; }
    result[n] = 0;
    *length = (size_t)n + 1;
    return result;
}
static void free_vector(char **v) {
    if (v) {
        for (size_t i = 0; v[i]; ++i) free(v[i]);
        free(v);
    }
}
static char **copy_vector(JNIEnv *env, jobjectArray array, int required) {
    if (!array) { invalid(env); return NULL; }
    jsize n = (*env)->GetArrayLength(env, array);
    if (n < required || n > 256) { invalid(env); return NULL; }
    char **v = calloc((size_t)n + 1, sizeof(*v));
    if (!v) { memory_error(env); return NULL; }
    size_t total = 0;
    for (jsize i = 0; i < n; ++i) {
        jbyteArray a = (jbyteArray)(*env)->GetObjectArrayElement(env, array, i);
        if ((*env)->ExceptionCheck(env)) { free_vector(v); return NULL; }
        size_t len = 0;
        v[i] = copy_string(env, a, &len);
        if (a) (*env)->DeleteLocalRef(env, a);
        total += len;
        if (!v[i] || total > 131072) {
            if (total > 131072) invalid(env);
            free_vector(v);
            return NULL;
        }
    }
    return v;
}
/* Opaque, non-reused handles. The registry lock protects only ownership,
 * never PTY I/O. A busy slot is exclusively borrowed by one native call.
 * NativeSession serializes ordinary callers; bypass attempts fail closed.
 * A closing or starting slot still consumes capacity. */
enum { JNI_SESSION_LIMIT=8 };
struct handle_slot {
    jlong id;
    struct elite_session *session;
    bool busy;
};
static pthread_mutex_t handles_lock=PTHREAD_MUTEX_INITIALIZER;
static struct handle_slot handles[JNI_SESSION_LIMIT];
static uint64_t next_handle=1;
static struct handle_slot *reserve_slot(JNIEnv *env) {
    struct handle_slot *slot=NULL;
    pthread_mutex_lock(&handles_lock);
    if(next_handle<=INT64_MAX) {
        for(unsigned i=0;i<JNI_SESSION_LIMIT;++i) if(!handles[i].id) {
            slot=&handles[i];
            *slot=(struct handle_slot){.id=(jlong)next_handle++,.busy=true};
            break;
        }
    }
    pthread_mutex_unlock(&handles_lock);
    if(!slot) elite_jni_throw(env,"java/io/IOException","Native session capacity exhausted");
    return slot;
}
static void reset_slot(struct handle_slot *slot) {
    pthread_mutex_lock(&handles_lock);
    *slot=(struct handle_slot){0};
    pthread_mutex_unlock(&handles_lock);
}
static struct handle_slot *borrow_slot(JNIEnv *env,jlong id) {
    struct handle_slot *slot=NULL;
    pthread_mutex_lock(&handles_lock);
    if(id>0) for(unsigned i=0;i<JNI_SESSION_LIMIT;++i)
        if(handles[i].id==id && handles[i].session && !handles[i].busy) {
            slot=&handles[i];slot->busy=true;break;
        }
    pthread_mutex_unlock(&handles_lock);
    if(!slot) elite_jni_throw(env,"java/lang/IllegalStateException","Invalid, closed or busy native session");
    return slot;
}
static void release_slot(struct handle_slot *slot) {
    pthread_mutex_lock(&handles_lock);
    slot->busy=false;
    pthread_mutex_unlock(&handles_lock);
}
static int valid_size(jint r, jint c) { return r >= 1 && c >= 1 && r <= 512 && c <= 512; }

JNIEXPORT jlong JNICALL Java_com_terminal_elite_engine_NativeSession_start0(
        JNIEnv *env, jclass cls, jbyteArray executable, jobjectArray argv,
        jobjectArray environment, jbyteArray directory, jint rows, jint cols) {
    (void)cls;
    if (!valid_size(rows, cols)) { invalid(env); return 0; }
    size_t length;
    char *exe = copy_string(env, executable, &length);
    if (!exe) return 0;
    char *cwd = copy_string(env, directory, &length);
    char **args = NULL, **envp = NULL;
    struct elite_session *s = NULL;
    struct handle_slot *slot=NULL;
    jlong result=0;
    if (!cwd) goto cleanup;
    args = copy_vector(env, argv, 1);
    if (!args) goto cleanup;
    envp = copy_vector(env, environment, 0);
    if (!envp) goto cleanup;
    if (exe[0] != '/' || cwd[0] != '/' || !args[0][0]) { invalid(env); goto cleanup; }
    slot=reserve_slot(env);
    if(!slot) goto cleanup;
    s = elite_session_start(exe, args, envp, cwd, (unsigned)rows, (unsigned)cols);
    if (!s) {
        int error=errno;
        reset_slot(slot);
        io_error(env, "PTY start", error);
    } else {
        pthread_mutex_lock(&handles_lock);
        slot->session=s;
        result=slot->id;
        slot->busy=false;
        pthread_mutex_unlock(&handles_lock);
    }
cleanup:
    free(exe);
    free(cwd);
    free_vector(args);
    free_vector(envp);
    return result;
}
static jint op_poll0(JNIEnv *env, struct elite_session *s, jint timeout) {
    if (timeout < 0 || timeout > 1000) { invalid(env); return -1; }
    enum elite_session_event event = elite_session_poll(s, timeout);
    if (event == ELITE_SESSION_ERROR) io_error(env, "PTY poll", errno);
    return (jint)event;
}
static jint op_write0(JNIEnv *env, struct elite_session *s, jbyteArray bytes) {
    if (!bytes) { invalid(env); return -1; }
    jsize n = (*env)->GetArrayLength(env, bytes);
    if (n > 65536) { invalid(env); return -1; }
    if (!n) return 0;
    /* Never pin a Java array across native I/O. The copy is at most 64 KiB. */
    jbyte *buffer=malloc((size_t)n);
    if(!buffer) { memory_error(env); return -1; }
    (*env)->GetByteArrayRegion(env,bytes,0,n,buffer);
    if((*env)->ExceptionCheck(env)) { free(buffer); return -1; }
    ssize_t count = elite_session_write(s, buffer, (size_t)n);
    int error = errno;
    free(buffer);
    if (count < 0) {
        if (error == EAGAIN || error == EWOULDBLOCK) return 0;
        io_error(env, "PTY write", error);
    }
    return (jint)count;
}
static void op_resize0(JNIEnv *env, struct elite_session *s, jint rows, jint cols) {
    if (!valid_size(rows, cols)) { invalid(env); return; }
    if (elite_session_resize(s, (unsigned)rows, (unsigned)cols) < 0)
        io_error(env, "PTY resize", errno);
}
static jint op_exit0(JNIEnv *env, struct elite_session *s) {
    int status;
    int result = elite_session_reap(s, &status);
    if (result < 0) io_error(env, "PTY wait", errno);
    if (result <= 0) return -1;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return -1;
}
static jint op_inputModes0(JNIEnv *env, struct elite_session *s) {
    (void)env;
    return (jint)elite_screen_input_modes(elite_session_screen(s));
}

static jboolean op_applicationCursor0(JNIEnv *env, struct elite_session *s) {
    (void)env;
    return elite_screen_application_cursor(elite_session_screen(s))?JNI_TRUE:JNI_FALSE;
}

static jintArray op_snapshot5(JNIEnv *env, struct elite_session *s) {
    const struct elite_screen *screen = elite_session_screen(s);
    unsigned rows, cols, row, col;
    elite_screen_dimensions(screen, &rows, &cols);
    elite_screen_cursor(screen, &row, &col);
    if(!valid_size((jint)rows,(jint)cols) || row>=rows || col>=cols) { invalid(env); return NULL; }
    size_t count = (size_t)rows * cols;
    jintArray a = (*env)->NewIntArray(env, (jsize)(5 + count * ELITE_CELL_FIELDS + rows));
    if (!a) return NULL;
    jint header[] = {(jint)rows, (jint)cols, (jint)row, (jint)col,
                     elite_screen_cursor_visible(screen) ? 1 : 0};
    (*env)->SetIntArrayRegion(env, a, 0, 5, header);
    const struct elite_cell *cells = elite_screen_cells(screen);
    jint buffer[128 * ELITE_CELL_FIELDS];
    for (size_t start = 0; start < count && !(*env)->ExceptionCheck(env); start += 128) {
        size_t n = count - start < 128 ? count - start : 128;
        for (size_t i = 0; i < n; ++i) {
            struct elite_cell cell = cells[start + i];
            buffer[ELITE_CELL_FIELDS*i] = (jint)cell.codepoint;
            buffer[ELITE_CELL_FIELDS*i+1] = cell.foreground;
            buffer[ELITE_CELL_FIELDS*i+2] = cell.background;
            buffer[ELITE_CELL_FIELDS*i+3] = cell.width;
            buffer[ELITE_CELL_FIELDS*i+ELITE_CELL_FIELDS-1] = cell.attributes;
            for (unsigned j=0; j<ELITE_MARK_LIMIT; ++j)
                buffer[ELITE_CELL_FIELDS*i+4+j] = j<cell.mark_count ? (jint)cell.marks[j] : 0;
        }
        (*env)->SetIntArrayRegion(env, a, (jsize)(5 + start*ELITE_CELL_FIELDS), (jsize)(ELITE_CELL_FIELDS*n), buffer);
    }
    if (!(*env)->ExceptionCheck(env)) {
        jint info[512];
        for(unsigned i=0;i<rows;++i) info[i]=(jint)elite_screen_selection_row_info(screen,i);
        (*env)->SetIntArrayRegion(env,a,(jsize)(5+count*ELITE_CELL_FIELDS),(jsize)rows,info);
    }
    return a;
}
/* A small metadata query accompanies each live frame. The high 32 bits
 * are the invalidation epoch, the low bits the visible history row count. */
static jlong op_historyInfo0(JNIEnv *env, struct elite_session *s) {
    (void)env;
    const struct elite_screen *screen = elite_session_screen(s);
    uint64_t info = ((uint64_t)elite_screen_history_epoch(screen) << 32) |
                    (uint64_t)elite_screen_history_count(screen);
    jlong result;
    memcpy(&result, &info, sizeof(result));
    return result;
}
static jintArray op_historySnapshot5(JNIEnv *env, struct elite_session *s) {
    const struct elite_screen *screen = elite_session_screen(s);
    unsigned cols;
    elite_screen_dimensions(screen, NULL, &cols);
    size_t rows = elite_screen_history_count(screen);
    if (rows > ELITE_HISTORY_LINE_LIMIT || cols < 1 || cols > 512 ||
            rows * cols > ELITE_HISTORY_BYTE_LIMIT / sizeof(struct elite_cell)) {
        invalid(env); return NULL;
    }
    jintArray a = (*env)->NewIntArray(env, (jsize)(2 + rows * cols * ELITE_CELL_FIELDS + rows));
    if (!a) return NULL;
    jint header[] = {(jint)rows, (jint)cols};
    (*env)->SetIntArrayRegion(env, a, 0, 2, header);
    jint buffer[128 * ELITE_CELL_FIELDS];
    for (size_t r = 0; r < rows && !(*env)->ExceptionCheck(env); ++r) {
        const struct elite_cell *line = elite_screen_history_row(screen, r);
        if (!line) { invalid(env); return NULL; }
        for (size_t start = 0; start < cols && !(*env)->ExceptionCheck(env); start += 128) {
            size_t n = cols - start < 128 ? cols - start : 128;
            for (size_t i = 0; i < n; ++i) {
                const struct elite_cell cell = line[start + i];
                buffer[ELITE_CELL_FIELDS*i] = (jint)cell.codepoint;
                buffer[ELITE_CELL_FIELDS*i+1] = cell.foreground;
                buffer[ELITE_CELL_FIELDS*i+2] = cell.background;
            buffer[ELITE_CELL_FIELDS*i+3] = cell.width;
            buffer[ELITE_CELL_FIELDS*i+ELITE_CELL_FIELDS-1] = cell.attributes;
            for (unsigned j=0; j<ELITE_MARK_LIMIT; ++j)
                buffer[ELITE_CELL_FIELDS*i+4+j] = j<cell.mark_count ? (jint)cell.marks[j] : 0;
            }
            (*env)->SetIntArrayRegion(env, a, (jsize)(2 + (r*cols + start)*ELITE_CELL_FIELDS),
                                     (jsize)(ELITE_CELL_FIELDS*n), buffer);
        }
    }
    if (rows && !(*env)->ExceptionCheck(env)) {
        jint info[ELITE_HISTORY_LINE_LIMIT];
        for(size_t i=0;i<rows;++i) info[i]=(jint)elite_screen_history_selection_row_info(screen,i);
        (*env)->SetIntArrayRegion(env,a,(jsize)(2+rows*cols*ELITE_CELL_FIELDS),(jsize)rows,info);
    }
    return a;
}
JNIEXPORT jint JNICALL Java_com_terminal_elite_engine_NativeSession_poll0(
        JNIEnv *env,jclass cls,jlong handle, jint timeout) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot) return -1;
    jint result=op_poll0(env,slot->session, timeout);
    release_slot(slot);
    return result;
}
JNIEXPORT jint JNICALL Java_com_terminal_elite_engine_NativeSession_write0(
        JNIEnv *env,jclass cls,jlong handle, jbyteArray bytes) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot) return -1;
    jint result=op_write0(env,slot->session, bytes);
    release_slot(slot);
    return result;
}
JNIEXPORT void JNICALL Java_com_terminal_elite_engine_NativeSession_resize0(
        JNIEnv *env,jclass cls,jlong handle, jint rows, jint cols) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot) return;
    op_resize0(env,slot->session, rows, cols);
    release_slot(slot);
}
JNIEXPORT void JNICALL Java_com_terminal_elite_engine_NativeSession_requestResize1(
        JNIEnv *env,jclass cls,jlong handle,jlong revision,jint rows,jint cols) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot)return;
    if(revision<=0 || !valid_size(rows,cols))invalid(env);
    else if(elite_session_request_resize(slot->session,(uint64_t)revision,(unsigned)rows,(unsigned)cols)<0)
        io_error(env,"PTY resize request",errno);
    release_slot(slot);
}

JNIEXPORT jlongArray JNICALL Java_com_terminal_elite_engine_NativeSession_geometry1(
        JNIEnv *env,jclass cls,jlong handle) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot)return NULL;
    struct elite_geometry g=elite_session_geometry(slot->session);
    release_slot(slot);
    const jlong fields[]={1,(jlong)g.requested,(jlong)g.applied,g.rows,g.columns,
        g.status,g.wait,g.error,(jlong)g.output_bytes,(jlong)g.applied_at};
    const jsize length=sizeof(fields)/sizeof(fields[0]);
    jlongArray result=(*env)->NewLongArray(env,length);
    if(result)(*env)->SetLongArrayRegion(env,result,0,length,fields);
    return result;
}

JNIEXPORT jint JNICALL Java_com_terminal_elite_engine_NativeSession_exit0(
        JNIEnv *env,jclass cls,jlong handle) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot) return -1;
    jint result=op_exit0(env,slot->session);
    release_slot(slot);
    return result;
}
JNIEXPORT jint JNICALL Java_com_terminal_elite_engine_NativeSession_inputModes0(
        JNIEnv *env,jclass cls,jlong handle) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot) return 0;
    jint result=op_inputModes0(env,slot->session);
    release_slot(slot);
    return result;
}
JNIEXPORT jboolean JNICALL Java_com_terminal_elite_engine_NativeSession_applicationCursor0(
        JNIEnv *env,jclass cls,jlong handle) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot) return JNI_FALSE;
    jboolean result=op_applicationCursor0(env,slot->session);
    release_slot(slot);
    return result;
}
JNIEXPORT jintArray JNICALL Java_com_terminal_elite_engine_NativeSession_snapshot5(
        JNIEnv *env,jclass cls,jlong handle) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot) return NULL;
    jintArray result=op_snapshot5(env,slot->session);
    release_slot(slot);
    return result;
}
JNIEXPORT void JNICALL Java_com_terminal_elite_engine_NativeSession_setHistoryLines0(
        JNIEnv *env,jclass cls,jlong handle,jint lines) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot)return;
    if(lines<ELITE_HISTORY_MIN_LINES || lines>ELITE_HISTORY_LINE_LIMIT ||
       !elite_session_set_history_lines(slot->session,(unsigned)lines))invalid(env);
    release_slot(slot);
}
JNIEXPORT jlong JNICALL Java_com_terminal_elite_engine_NativeSession_historyInfo0(
        JNIEnv *env,jclass cls,jlong handle) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot) return 0;
    jlong result=op_historyInfo0(env,slot->session);
    release_slot(slot);
    return result;
}
JNIEXPORT jintArray JNICALL Java_com_terminal_elite_engine_NativeSession_historySnapshot5(
        JNIEnv *env,jclass cls,jlong handle) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot) return NULL;
    jintArray result=op_historySnapshot5(env,slot->session);
    release_slot(slot);
    return result;
}
JNIEXPORT void JNICALL Java_com_terminal_elite_engine_NativeSession_close0(
        JNIEnv *env,jclass cls,jlong handle) {
    (void)cls;
    struct handle_slot *slot=borrow_slot(env,handle);
    if(!slot) return;
    elite_session_destroy(slot->session);
    reset_slot(slot);
}
