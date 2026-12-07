package com.terminal.elite.engine;

import android.content.Context;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.os.Build;
import android.os.PersistableBundle;
import android.view.ScaleGestureDetector;
import android.widget.PopupWindow;
import android.widget.LinearLayout;
import android.widget.Button;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.text.InputType;

/**
 * Own renderer of the engine's immutable frames. The external owner retains
 * the controller across view recreation and explicitly closes it.
 * All view operations take place on the main thread.
 */
public final class TerminalView extends View {
    public interface InputRejectedListener { void onInputRejected(); }
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] backgroundColors=new int[512];
    private final char[] glyph=new char[2*(1+NativeSession.MARK_LIMIT)];
    private SessionController session;
    private SessionController.Frame displayed;
    private SessionController.HistoryFrame browsing;
    private int historyBack, pendingLines;
    private long pendingHistory;
    private int touchPointer=-1;
    private float touchStartX,touchStartY,touchLastY,touchRemainder;
    private TerminalSelection selection;
    private SessionController.Frame selectedFrame;
    private SessionController.HistoryFrame selectedHistory;
    private int selectedBack;
    private long selectionHistoryRequest,selectionHistoryDeadline;
    private boolean selectionAllPending;
    private float selectionDragX,selectionDragY;
    private int selectionScrollDirection;
    private final Runnable selectionScroll=new Runnable(){
        @Override public void run(){
            if(!selectionValid()||touchPointer==-1||!touchDragging||selectionScrollDirection==0)return;
            if(selectedHistory!=null){
                int next=Math.max(0,Math.min(selectedHistory.historyRows(),selectedBack+selectionScrollDirection));
                if(next!=selectedBack){
                    selectedBack=next;
                    int row=selectionScrollDirection>0?0:visibleRows(selectedFrame)-1;
                    int col=cellCol(movingHandle==0?selectionDragX:handleStartX+selectionDragX-touchStartX,selectedFrame);
                    moveSelectionTo(row,col);
                }
            }
            postDelayed(this,45);
        }
    };
    private PopupWindow selectionMenu;
    private android.app.AlertDialog pendingPaste;
    private final ScaleGestureDetector scaleDetector;
    public static final int MIN_FONT_SP=8, MAX_FONT_SP=20;
    public static float normalizeStoredFontSp(float value){
        return !Float.isFinite(value)||value<MIN_FONT_SP?14f:Math.min(MAX_FONT_SP,value);
    }
    private float textSp=14f, gestureSp;
    private boolean multiTouch;
    private int movingHandle;
    private float handleStartX,handleStartY;
    public static final int HANDLE_MIN_DP=16, HANDLE_DEFAULT_DP=24, HANDLE_MAX_DP=40;
    public static final String HANDLE_SIZE_PREF="selection_handle_dp";
    private static final int HANDLE_TOUCH_RADIUS_DP=30;
    private int handleSizeDp=HANDLE_DEFAULT_DP;
    // Normalized vector geometry, allocated once. The end is the mirror of
    // the start: both tips point upward and into the selected range.
    private static final int HANDLE_NEON=0xff32d3ff;
    private static final float HANDLE_SIDE=1.20f,HANDLE_TOP=1.42f,HANDLE_BOTTOM=1.20f;
    private final Paint handlePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path handleTip=createHandleTip();
    private final RadialGradient handleBody=new RadialGradient(0f,0f,1f,
        new int[]{0xff05090e,0xff07121c,0xff0a263b},new float[]{0f,.72f,1f},Shader.TileMode.CLAMP);
    private static Path createHandleTip(){
        Path p=new Path();
        p.moveTo(.22f,-.94f);
        p.cubicTo(.43f,-.98f,.70f,-1.19f,.87f,-1.22f);
        p.cubicTo(1.03f,-1.25f,1.03f,-1.10f,.99f,-.97f);
        p.cubicTo(.93f,-.76f,.91f,-.56f,.91f,-.36f);
        p.close();
        return p;
    }
    private void drawSelectionHandle(Canvas canvas,float x,float y,float radius,boolean end){
        if(radius<=0f)return;
        int saved=canvas.save();
        canvas.translate(x,y);canvas.scale(end?-radius:radius,radius);
        Paint p=handlePaint;p.setShader(null);p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);p.setStyle(Paint.Style.STROKE);
        // Layered vector strokes produce a bounded neon halo on hardware
        // canvases without a bitmap, software layer or blur allocation.
        p.setColor(0x1232d3ff);p.setStrokeWidth(.30f);
        canvas.drawPath(handleTip,p);canvas.drawCircle(0,0,1,p);
        p.setColor(0x2632d3ff);p.setStrokeWidth(.17f);
        canvas.drawPath(handleTip,p);canvas.drawCircle(0,0,1,p);
        p.setStyle(Paint.Style.FILL);p.setColor(0xff10354d);
        canvas.drawPath(handleTip,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.067f);p.setColor(HANDLE_NEON);
        canvas.drawPath(handleTip,p);
        p.setStyle(Paint.Style.FILL);p.setShader(handleBody);
        canvas.drawCircle(0,0,1,p);
        p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setColor(HANDLE_NEON);
        canvas.drawCircle(0,0,1,p);
        p.setStyle(Paint.Style.FILL);
        canvas.restoreToCount(saved);
    }
    public int selectionHandleSizeDp(){return handleSizeDp;}
    public void setSelectionHandleSizeDp(int value){
        if(value<HANDLE_MIN_DP||value>HANDLE_MAX_DP)throw new IllegalArgumentException("Invalid selection handle size");
        handleSizeDp=value;
        invalidate();
    }
    private final android.content.SharedPreferences appearance;
    private boolean restoringSize;
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    public float textSizeSp(){return textSp;}
    /** Pixel height required for the requested number of complete text rows. */
    public int minimumViewportHeight(int rows){
        return getPaddingTop()+getPaddingBottom()+(int)Math.ceil(Math.max(1,rows)*cellHeight);
    }
    private void saveSize(){appearance.edit().putFloat("font_sp",textSp).apply();}

    private boolean touchDragging;
    private final Runnable selectOnHold=() -> {
        if(touchPointer!=-1 && !touchDragging && beginSelection(touchStartX,touchStartY)) {
            touchDragging=true;
            if(getParent()!=null) getParent().requestDisallowInterceptTouchEvent(true);
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        }
    };
    private final int touchSlop;
    private InputRejectedListener rejection;
    private float cellWidth=1, cellHeight=1, baseline=1;
    private int requestedRows,requestedColumns;
    private boolean scheduled;
    private long inputGeneration, sessionGeneration, observedRejectedPastes;
    private final Runnable refresh=new Runnable() {
        @Override public void run() {
            scheduled=false;
            if(!visible() || session==null) return;
            long rejected=session.rejectedPastes();
            if(rejected!=observedRejectedPastes) {
                observedRejectedPastes=rejected;
                android.widget.Toast.makeText(getContext(),"Colagem cancelada: modo do terminal alterado.",android.widget.Toast.LENGTH_SHORT).show();
            }
            SessionController.Frame next=session.frame();
            if(scrollLocked && (displayed==null || !displayed.compatible(next))) scrollLocked=false;
            if(!scrollLocked && next!=displayed) {
                displayed=next;
                invalidate();
            }
            SessionController.State state=session.state();
            if(state==SessionController.State.STARTING || state==SessionController.State.RUNNING ||
                state==SessionController.State.DRAINING) schedule();
            else {
                // Re-read the final frame after observing the terminal state.
                next=session.frame();
                if(next!=displayed) { displayed=next; invalidate(); }
            }
            syncHistory();
            if(selection!=null && !selectionValid()) clearSelection();
            syncSelectionHistory();
            if(selectionHistoryRequest!=0)schedule();
        }
    };
    public TerminalView(Context context) { this(context,null); }
    public TerminalView(Context context,AttributeSet attrs) {
        super(context,attrs);
        touchSlop=ViewConfiguration.get(context).getScaledTouchSlop();
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription("Terminal");
        paint.setTypeface(Typeface.MONOSPACE);
        appearance=context.getSharedPreferences("elite-terminal-appearance",Context.MODE_PRIVATE);
        Object handle=appearance.getAll().get(HANDLE_SIZE_PREF);
        if(handle instanceof Integer&&(Integer)handle>=HANDLE_MIN_DP&&(Integer)handle<=HANDLE_MAX_DP)
            handleSizeDp=(Integer)handle;
        Object stored=appearance.getAll().get("font_sp");
        float saved=stored instanceof Number?((Number)stored).floatValue():14f;
        saved=normalizeStoredFontSp(saved);
        if(stored instanceof Number && ((Number)stored).floatValue()!=saved)
            appearance.edit().putFloat("font_sp",saved).apply();
        restoringSize=true;setTextSizeSp(saved);restoringSize=false;
        scaleDetector=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){
                clearSelection();removeCallbacks(selectOnHold);multiTouch=true;gestureSp=textSp;return true;
            }
            @Override public boolean onScale(ScaleGestureDetector d){
                float factor=d.getScaleFactor();
                if(Float.isFinite(factor)&&factor>0){
                    gestureSp=Math.max(MIN_FONT_SP,Math.min(MAX_FONT_SP,gestureSp*factor));
                    if(gestureSp!=textSp&&(gestureSp==MIN_FONT_SP||gestureSp==MAX_FONT_SP||Math.abs(gestureSp-textSp)>=.12f))setTextSizeSp(gestureSp);
                }
                return true;
            }
            @Override public void onScaleEnd(ScaleGestureDetector d){saveSize();}
        });
        scaleDetector.setQuickScaleEnabled(false);scaleDetector.setStylusScaleEnabled(false);
    }
    public void setSession(SessionController value) {
        if(session==value) return;
        stopRefresh();
        dismissPaste();
        clearSelection();
        removeCallbacks(selectOnHold);
        touchPointer=-1;
        resetHistory();
        session=value;
        scrollLocked=false;
        setAuxiliaryModifiers(false,false);
        sessionGeneration++;
        observedRejectedPastes=value==null?0:value.rejectedPastes();
        inputGeneration++;
        handledKeys.clear();
        displayed=value==null?null:value.frame();
        requestedRows=requestedColumns=0;
        requestDimensions();
        invalidate();
        schedule();
        InputMethodManager manager=(InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if(manager!=null && hasFocus()) manager.restartInput(this);
    }
    public void setInputRejectedListener(InputRejectedListener value) { rejection=value; }
    public void setTerminalTypeface(Typeface typeface,float sp) {
        paint.setTypeface(java.util.Objects.requireNonNull(typeface));
        setTextSizeSp(sp);
    }
    public void setTextSizeSp(float sp) {
        if(!Float.isFinite(sp) || sp<MIN_FONT_SP || sp>MAX_FONT_SP) throw new IllegalArgumentException("Invalid text size");
        clearSelection();
        textSp=sp;
        if(!restoringSize&&!multiTouch)saveSize();
        paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,sp,getResources().getDisplayMetrics()));
        cellWidth=Math.max(1,(float)Math.ceil(paint.measureText("M")));
        Paint.FontMetrics metrics=paint.getFontMetrics();
        cellHeight=Math.max(1,(float)Math.ceil(metrics.descent-metrics.ascent));
        baseline=-metrics.ascent;
        requestDimensions();
        invalidate();
    }
    private boolean visible() { return isAttachedToWindow() && getWindowVisibility()==VISIBLE && isShown(); }
    private void schedule() {
        if(!scheduled && session!=null && visible()) {
            scheduled=true;
            postDelayed(refresh,33);
        }
    }
    private void stopRefresh() {
        if(refresh!=null) removeCallbacks(refresh);
        scheduled=false;
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        schedule();
    }
    @Override protected void onDetachedFromWindow() {
        stopRefresh();
        dismissPaste();
        clearSelection();
        removeCallbacks(selectOnHold);
        touchPointer=-1;
        resetHistory();
        inputGeneration++;
        handledKeys.clear();
        sessionGeneration++;
        super.onDetachedFromWindow();
    }
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if(visibility==VISIBLE) schedule(); else { stopRefresh(); dismissPaste(); clearSelection(); removeCallbacks(selectOnHold); touchPointer=-1; }
    }
    @Override protected void onVisibilityChanged(View changedView,int visibility) {
        super.onVisibilityChanged(changedView,visibility);
        if(visibility==VISIBLE) schedule(); else { stopRefresh(); dismissPaste(); clearSelection(); removeCallbacks(selectOnHold); touchPointer=-1; }
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        clearSelection();
        requestDimensions();
    }
    private int completeColumns() {
        return Math.max(0,Math.min(512,(int)((getWidth()-getPaddingLeft()-getPaddingRight())/cellWidth)));
    }
    private int completeRows() {
        return Math.max(0,Math.min(512,(int)((getHeight()-getPaddingTop()-getPaddingBottom())/cellHeight)));
    }
    private void requestDimensions() {
        if(session==null || getWidth()<=0 || getHeight()<=0) return;
        // The reflow grid needs room for a wide glyph. Keep the PTY
        // geometry while layout cannot fit even that minimum.
        int cols=completeColumns(), rows=completeRows();
        if(cols<2 || rows<1) return;
        if(rows!=requestedRows || cols!=requestedColumns) {
            if(session.resize(rows,cols)) {
                scrollLocked=false;
                resetHistory();
                requestedRows=rows;
                requestedColumns=cols;
            }
        }
    }
    private void resetHistory() {
        clearSelection();
        browsing=null;
        historyBack=pendingLines=0;
        pendingHistory=0;
        invalidate();
    }
    private void syncHistory() {
        if(browsing!=null && !browsing.compatible(displayed)) resetHistory();
        if(session==null) return;
        SessionController.State state=session.state();
        if(state==SessionController.State.CLOSED || state==SessionController.State.FAILED) {
            if(browsing!=null || pendingHistory!=0) resetHistory();
            return;
        }
        if(pendingHistory==0) return;
        SessionController.HistoryFrame next=session.historyFrame();
        boolean ended=state==SessionController.State.EXITED;
        if(next!=null && (next.request()>=pendingHistory || ended) && next.compatible(displayed)) {
            browsing=next;
            historyBack=Math.max(0,Math.min(next.historyRows(),pendingLines));
            pendingHistory=0;
            pendingLines=0;
            if(historyBack==0) resetHistory(); else invalidate();
        } else if(ended || state==SessionController.State.FAILED || state==SessionController.State.CLOSED) {
            resetHistory();
        }
    }
    /** Positive lines reveal older output; zero offset shows the live terminal. */
    public boolean scrollHistoryBy(int lines) {
        if(session==null || displayed==null || lines==0) return false;
        clearSelection();
        syncHistory();
        if(browsing!=null) {
            int next=(int)Math.max(0,Math.min((long)browsing.historyRows(),(long)historyBack+lines));
            if(next==historyBack) return false;
            historyBack=next;
            if(next==0) resetHistory(); else invalidate();
            return true;
        }
        if(pendingHistory!=0) {
            pendingLines=(int)Math.max(0,Math.min(NativeSession.HISTORY_LINE_LIMIT,(long)pendingLines+lines));
            if(pendingLines==0) resetHistory();
            return true;
        }
        if(lines<0 || displayed.historyRows()==0) return false;
        if(session.state()==SessionController.State.EXITED) {
            SessionController.HistoryFrame last=session.historyFrame();
            if(last==null || !last.compatible(displayed)) return false;
            browsing=last;
            historyBack=Math.min(lines,last.historyRows());
            if(historyBack==0) { resetHistory(); return false; }
            invalidate();
            return true;
        }
        long request=session.requestHistory();
        if(request==0) return false;
        pendingHistory=request;
        pendingLines=Math.min(lines,NativeSession.HISTORY_LINE_LIMIT);
        schedule();
        return true;
    }
    private boolean selectionValid() {
        return selection!=null && session!=null && selectedFrame!=null &&
            selectedFrame.compatible(session.frame()) &&
            session.state()!=SessionController.State.CLOSED &&
            session.state()!=SessionController.State.FAILED;
    }
    private int selectionTop(){return selectedHistory==null?0:selectedHistory.historyRows()-selectedBack;}
    private int viewportCell(int cell){return cell-selectionTop()*selectedFrame.columns();}
    private boolean visibleHandle(int cell){
        int local=viewportCell(cell);
        return local>=0&&local<visibleRows(selectedFrame)*selectedFrame.columns();
    }
    private void stopSelectionScroll(){
        selectionScrollDirection=0;removeCallbacks(selectionScroll);
    }
    private void updateSelectionScroll(float x,float y){
        selectionDragX=x;selectionDragY=y;
        float top=getPaddingTop(),bottom=top+visibleRows(selectedFrame)*cellHeight;
        float edge=Math.min(dp(32),Math.max(cellHeight,(bottom-top)/4f));
        int direction=y<top+edge?1:y>bottom-edge?-1:0;
        if(direction==selectionScrollDirection)return;
        stopSelectionScroll();selectionScrollDirection=direction;
        if(direction!=0)postDelayed(selectionScroll,45);
    }
    private void moveSelectionTo(int row,int col){
        row+=selectionTop();
        if(movingHandle==1)selection.moveStart(row,col);
        else if(movingHandle==2)selection.moveEnd(row,col);
        else selection.extend(row,col);
        invalidate();
    }
    private void syncSelectionHistory(){
        if(selectionHistoryRequest==0)return;
        if(!selectionValid()){clearSelection();return;}
        SessionController.HistoryFrame next=session.historyFrame();
        if(next!=null&&next.request()>=selectionHistoryRequest&&next.compatible(selectedFrame)){
            boolean all=selectionAllPending;
            selectionHistoryRequest=0;selectionAllPending=false;
            if(next.liveRevision()!=selectedFrame.revision()&&!all){
                clearSelection();copyUnavailable();return;
            }
            if(all){
                selectedHistory=next;selectedBack=0;
                selection=new TerminalSelection(TerminalSelection.document(selectedFrame,next),0,0);
                selection.selectAll();
            }else{
                selection.rebase(TerminalSelection.document(selectedFrame,next),next.historyRows());
                selectedHistory=next;selectedBack=0;
            }
            invalidate();
            if(touchPointer==-1)showSelectionActions();
        }else if(android.os.SystemClock.uptimeMillis()>=selectionHistoryDeadline){
            clearSelection();copyUnavailable();
        }
    }
    private void clearSelection() {
        stopSelectionScroll();
        selectionHistoryRequest=0;selectionAllPending=false;
        selection=null;
        selectedFrame=null;
        selectedHistory=null;
        selectedBack=0;
        dismissSelectionMenu();
        invalidate();
    }
    private int visibleRows(SessionController.Frame f) {
        return Math.min(f.rows(),Math.max(0,(int)((getHeight()-getPaddingTop()-getPaddingBottom())/cellHeight)));
    }
    private int visibleCols(SessionController.Frame f) {
        return Math.min(f.columns(),Math.max(0,(int)((getWidth()-getPaddingLeft()-getPaddingRight())/cellWidth)));
    }
    private int cellRow(float y,SessionController.Frame f) {
        return Math.max(0,Math.min(visibleRows(f)-1,(int)((y-getPaddingTop())/cellHeight)));
    }
    private int cellCol(float x,SessionController.Frame f) {
        return Math.max(0,Math.min(visibleCols(f)-1,(int)((x-getPaddingLeft())/cellWidth)));
    }
    private boolean beginSelection(float x,float y) {
        if(session==null || displayed==null || pendingHistory!=0 ||
           visibleRows(displayed)==0 || visibleCols(displayed)!=displayed.columns() ||
           x<getPaddingLeft() || y<getPaddingTop() ||
           x>=getPaddingLeft()+visibleCols(displayed)*cellWidth ||
           y>=getPaddingTop()+visibleRows(displayed)*cellHeight) return false;
        if(!displayed.compatible(session.frame()) || (browsing!=null && !browsing.compatible(displayed))) return false;
        clearSelection();
        selectedFrame=displayed;
        selectedHistory=browsing;
        selectedBack=browsing==null?0:historyBack;
        selection=new TerminalSelection(TerminalSelection.document(selectedFrame,selectedHistory),
            selectionTop()+cellRow(y,selectedFrame),cellCol(x,selectedFrame));
        if(selectedHistory==null&&selectedFrame.historyRows()>0){
            selectionHistoryRequest=session.requestHistory();
            selectionHistoryDeadline=android.os.SystemClock.uptimeMillis()+3000;
            if(selectionHistoryRequest==0){clearSelection();return false;}
            schedule();
        }
        selection.selectToken();
        if(!selectionValid()) { clearSelection(); return false; }
        invalidate();
        return true;
    }
    private void extendSelection(float x,float y) {
        if(!selectionValid()) { clearSelection(); return; }
        moveSelectionTo(cellRow(y,selectedFrame),cellCol(x,selectedFrame));
    }
    private boolean copyUnavailable(){
        android.widget.Toast.makeText(getContext(),"Não foi possível copiar. Selecione o texto e tente novamente.",android.widget.Toast.LENGTH_SHORT).show();
        return false;
    }
    /** Clipboard writes require an explicit copy action; never log selected text. */
    public boolean copySelection() { return copySelection(false); }
    private boolean copySelection(boolean protectedCopy) {
        if(!selectionValid()) { clearSelection(); return copyUnavailable(); }
        if(selectionHistoryRequest!=0)return copyUnavailable();
        ClipboardManager manager=(ClipboardManager)getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if(manager==null) return copyUnavailable();
        String text=selection.text();
        if(text.isEmpty())return copyUnavailable();
        if(text.length()>262144) {
            android.widget.Toast.makeText(getContext(),"Seleção muito extensa. Copie em partes.",android.widget.Toast.LENGTH_SHORT).show();
            return false;
        }
        ClipData clip=ClipData.newPlainText("Terminal Elite",text);
        if(Build.VERSION.SDK_INT>=24 && (protectedCopy || selection.isSensitive(text))) {
            PersistableBundle extras=new PersistableBundle();
            // The literal is understood on API 33+; older platforms ignore it.
            extras.putBoolean("android.content.extra.IS_SENSITIVE",true);
            ClipDescription description=clip.getDescription();
            description.setExtras(extras);
        }
        try { manager.setPrimaryClip(clip); }
        catch(SecurityException | IllegalStateException | android.os.BadParcelableException denied) { return copyUnavailable(); }
        if(selectedHistory!=null&&selectedBack>0){browsing=selectedHistory;historyBack=selectedBack;}
        clearSelection();
        return true;
    }
    private void dismissSelectionMenu(){
        PopupWindow old=selectionMenu;selectionMenu=null;if(old!=null)old.dismiss();
    }
    private void selectAllAvailable(){
        if(!selectionValid())return;
        if(selectionHistoryRequest!=0){
            selectionAllPending=true;dismissSelectionMenu();return;
        }
        selection.selectAll();invalidate();showSelectionActions();
    }
    private void showSelectionActions(){
        if(!selectionValid()){clearSelection();return;}
        dismissSelectionMenu();
        LinearLayout bar=new LinearLayout(getContext());bar.setPadding(dp(4),dp(4),dp(4),dp(4));
        GradientDrawable surface=new GradientDrawable();surface.setColor(0xff101d29);surface.setCornerRadius(dp(10));surface.setStroke(dp(1),0xff32d3ff);bar.setBackground(surface);
        String[] labels={"Copiar","Colar","Selecionar tudo"};
        for(int i=0;i<labels.length;i++){
            final int action=i;Button button=new Button(getContext());button.setAllCaps(false);button.setText(labels[i]);
            button.setTextColor(0xff58b8ff);button.setTextSize(14);button.setMinWidth(dp(48));button.setMinimumWidth(dp(48));button.setPadding(dp(9),0,dp(9),0);
            GradientDrawable item=new GradientDrawable();item.setColor(0xff101d29);item.setCornerRadius(dp(7));
            button.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x5058b8ff),item,null));
            bar.addView(button,new LinearLayout.LayoutParams(-2,dp(48)));
            if(action==0){
                // Explicit fallback for secrets without a recognizable format.
                button.setContentDescription("Copiar. Mantenha pressionado para copiar como conteúdo sensível.");
                button.setOnLongClickListener(v->{copySelection(true);return true;});
            }
            button.setOnClickListener(v->{
                // Keep the current selection/menu on a failed copy.
                // A successful copy clears it itself.
                if(action==0)copySelection();
                else if(action==1){clearSelection();requestFocus();pasteClipboard();}
                else selectAllAvailable();
            });
        }
        PopupWindow popup=new PopupWindow(bar,-2,-2,false);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        popup.setOutsideTouchable(true);popup.setElevation(dp(8));popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setOnDismissListener(()->{if(selectionMenu==popup)selectionMenu=null;});
        bar.measure(View.MeasureSpec.UNSPECIFIED,View.MeasureSpec.UNSPECIFIED);
        int[] location=new int[2];getLocationInWindow(location);
        int row=Math.max(0,viewportCell(selection.first())/selectedFrame.columns());
        int x=location[0]+Math.max(0,(getWidth()-bar.getMeasuredWidth())/2);
        int y=location[1]+getPaddingTop()+Math.round(row*cellHeight)-bar.getMeasuredHeight()-dp(6);
        if(y<location[1]){
            float lowest=visibleHandle(selection.last())?handleY(viewportCell(selection.last()),selectedFrame):
                visibleHandle(selection.first())?handleY(viewportCell(selection.first()),selectedFrame):0;
            y=location[1]+getPaddingTop()+Math.round(lowest+HANDLE_BOTTOM*handleRadius(selectedFrame))+dp(6);
        }
        y=Math.min(y,location[1]+Math.max(0,getHeight()-bar.getMeasuredHeight()));
        selectionMenu=popup;popup.showAtLocation(this,Gravity.TOP|Gravity.LEFT,x,y);
    }
    public boolean selectingText(){return selectionValid();}
    private float handleRadius(SessionController.Frame frame){
        return Math.max(0,Math.min(dp(handleSizeDp)/2f,
            Math.min(visibleCols(frame)*cellWidth/(2*HANDLE_SIDE),
                visibleRows(frame)*cellHeight/(HANDLE_TOP+HANDLE_BOTTOM))));
    }
    private float handleX(int cell,boolean end,SessionController.Frame frame){
        float right=visibleCols(frame)*cellWidth;
        float radius=handleRadius(frame);
        float boundary=(cell%frame.columns()+(end?1:0))*cellWidth;
        float center=boundary+(end?.88f:-.88f)*radius;
        return Math.max(HANDLE_SIDE*radius,Math.min(right-HANDLE_SIDE*radius,center));
    }
    private float handleY(int cell,SessionController.Frame frame){
        float bottom=visibleRows(frame)*cellHeight;
        float radius=handleRadius(frame);
        float center=(cell/frame.columns()+1)*cellHeight+1.20f*radius;
        return Math.max(HANDLE_TOP*radius,Math.min(bottom-HANDLE_BOTTOM*radius,center));
    }
    private int nearestHandle(float x,float y){
        if(!selectionValid())return 0;
        int first=selection.first(),last=selection.last();
        x-=getPaddingLeft();y-=getPaddingTop();
        double start=visibleHandle(first)?Math.hypot(x-handleX(viewportCell(first),false,selectedFrame),y-handleY(viewportCell(first),selectedFrame)):Double.POSITIVE_INFINITY;
        double end=visibleHandle(last)?Math.hypot(x-handleX(viewportCell(last),true,selectedFrame),y-handleY(viewportCell(last),selectedFrame)):Double.POSITIVE_INFINITY;
        return Math.min(start,end)<=dp(HANDLE_TOUCH_RADIUS_DP)?(start<=end?1:2):0;
    }
    private void moveSelectedHandle(float x,float y){
        if(movingHandle==0||!selectionValid())return;
        int row=cellRow(handleStartY+y-touchStartY,selectedFrame);
        int column=cellCol(handleStartX+x-touchStartX,selectedFrame);
        moveSelectionTo(row,column);
    }
    private float handleDragThreshold(){
        return Math.min(touchSlop,Math.max(1f,Math.min(cellWidth,cellHeight)/2f));
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN)multiTouch=false;
        scaleDetector.onTouchEvent(event);
        if(event.getPointerCount()>1||multiTouch){
            multiTouch=true;removeCallbacks(selectOnHold);touchPointer=-1;
            if(event.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN){clearSelection();if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);}
            if(event.getActionMasked()==MotionEvent.ACTION_UP||event.getActionMasked()==MotionEvent.ACTION_CANCEL){
                saveSize();multiTouch=false;touchDragging=false;
                if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
            }
            return true;
        }
        switch(event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchPointer=event.getPointerId(0);
                touchStartX=event.getX(0);
                touchStartY=touchLastY=event.getY(0);
                touchRemainder=0;
                touchDragging=false;
                movingHandle=nearestHandle(touchStartX,touchStartY);
                dismissSelectionMenu();
                removeCallbacks(selectOnHold);
                if(movingHandle==0)postDelayed(selectOnHold,ViewConfiguration.getLongPressTimeout());
                else{
                    if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
                    int cell=viewportCell(movingHandle==1?selection.first():selection.last());
                    handleStartX=getPaddingLeft()+(cell%selectedFrame.columns()+.5f)*cellWidth;
                    handleStartY=getPaddingTop()+(cell/selectedFrame.columns()+.5f)*cellHeight;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                int index=event.findPointerIndex(touchPointer);
                if(index<0) return true;
                float y=event.getY(index);
                float x=event.getX(index);
                float dragThreshold=movingHandle==0?touchSlop:handleDragThreshold();
                if(!touchDragging && (Math.abs(y-touchStartY)>dragThreshold || Math.abs(x-touchStartX)>dragThreshold)) {
                    removeCallbacks(selectOnHold);
                    touchDragging=true;
                    touchLastY=touchStartY;
                    if(getParent()!=null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if(touchDragging && selection!=null) {
                    if(movingHandle!=0&&selectionValid()){
                        moveSelectedHandle(x,y);
                    }else extendSelection(x,y);
                    updateSelectionScroll(x,y);
                } else if(touchDragging) {
                    touchRemainder+=y-touchLastY;
                    int lines=(int)(touchRemainder/cellHeight);
                    if(lines!=0) {
                        touchRemainder-=lines*cellHeight;
                        scrollHistoryBy(lines);
                    }
                }
                touchLastY=y;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                removeCallbacks(selectOnHold);
                clearSelection();
                touchDragging=true;
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if(event.getPointerId(event.getActionIndex())==touchPointer) touchPointer=-1;
                return true;
            case MotionEvent.ACTION_UP:
                stopSelectionScroll();
                removeCallbacks(selectOnHold);
                // ACTION_UP may contain a newer coordinate than the last MOVE.
                // Commit it before displaying the contextual actions.
                int released=event.findPointerIndex(touchPointer);
                if(movingHandle!=0&&released>=0&&selectionValid()){
                    float finalX=event.getX(released),finalY=event.getY(released);
                    float threshold=handleDragThreshold();
                    if(touchDragging||Math.abs(finalX-touchStartX)>threshold||Math.abs(finalY-touchStartY)>threshold){
                        touchDragging=true;
                        moveSelectedHandle(finalX,finalY);
                    }
                }
                boolean click=!touchDragging && touchPointer!=-1;
                touchPointer=-1;
                if(getParent()!=null) getParent().requestDisallowInterceptTouchEvent(false);
                if(selection!=null) {
                    if(click&&movingHandle==0) clearSelection(); else showSelectionActions();
                } else if(click) performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(selectOnHold);
                clearSelection();
                touchPointer=-1;
                if(getParent()!=null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default: return super.onTouchEvent(event);
        }
    }
    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        if(event.getActionMasked()==MotionEvent.ACTION_SCROLL) {
            float axis=event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if(axis!=0) {
                int lines=axis>0?Math.max(1,Math.round(axis*3)):Math.min(-1,Math.round(axis*3));
                if(scrollHistoryBy(lines)) return true;
            }
        }
        return super.onGenericMotionEvent(event);
    }
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        boolean older=displayed!=null && (browsing==null ? displayed.historyRows()>0 :
            historyBack<browsing.historyRows());
        boolean newer=historyBack>0 || pendingHistory!=0;
        info.setScrollable(older || newer);
        if(older) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        if(newer) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        if(selectionValid()) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_COPY);
    }
    @Override public boolean performAccessibilityAction(int action,Bundle args) {
        if(action==AccessibilityNodeInfo.ACTION_COPY && copySelection()) return true;
        int page=displayed==null?1:Math.max(1,displayed.rows()-1);
        if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD && scrollHistoryBy(page)) return true;
        if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD && scrollHistoryBy(-page)) return true;
        return super.performAccessibilityAction(action,args);
    }

    private void drawBackgroundRuns(Canvas canvas,int columns,float y) {
        for(int start=0;start<columns;) {
            int end=TerminalBackgroundRuns.end(backgroundColors,start,columns);
            int color=backgroundColors[start];
            if(color!=0) {
                paint.setColor(color);
                canvas.drawRect(start*cellWidth,y,end*cellWidth,y+cellHeight,paint);
            }
            start=end;
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if(getBackground()==null) canvas.drawColor(TerminalPalette.DEFAULT_BACKGROUND);
        boolean selecting=selectionValid();
        SessionController.Frame frame=selecting?selectedFrame:displayed;
        if(frame==null) return;
        SessionController.HistoryFrame old=selecting?selectedHistory:browsing;
        int back=selecting?selectedBack:historyBack;
        boolean historical=old!=null && (selecting||back>0) && old.compatible(frame);
        int save=canvas.save();
        canvas.clipRect(getPaddingLeft(),getPaddingTop(),getWidth()-getPaddingRight(),getHeight()-getPaddingBottom());
        canvas.translate(getPaddingLeft(),getPaddingTop());
        // PTY and renderer use the same whole-cell geometry. In-flight
        // frames may have older dimensions; never paint a partial cell
        // beyond the usable area while the worker applies the resize.
        int rows=Math.min(frame.rows(),completeRows());
        int cols=Math.min(frame.columns(),completeColumns());
        paint.setStyle(Paint.Style.FILL);
        boolean solidCursor=blockCursor && !selecting && !historical && frame.cursorVisible();
        for(int r=0;r<rows;r++) {
            float y=r*cellHeight;
            // Paint complete background row before glyphs.
            for(int c=0;c<cols;c++) {
                int fg=historical?old.foreground(back,r,c):frame.foreground(r,c);
                int bgCode=historical?old.background(back,r,c):frame.background(r,c);
                int attrs=historical?old.attributes(back,r,c):frame.attributes(r,c);
                int bg=TerminalPalette.background(fg,bgCode,attrs);
                // Only the default, non-inverted cell is transparent over artwork.
                // An explicit color that happens to equal the default stays opaque.
                backgroundColors[c]=bg!=TerminalPalette.DEFAULT_BACKGROUND ||
                    (getBackground()!=null && (bgCode!=16 || (attrs&TerminalPalette.INVERSE)!=0)) ? bg : 0;
            }
            drawBackgroundRuns(canvas,cols,y);
            if(solidCursor && r==frame.cursorRow() && frame.cursorColumn()<cols) {
                paint.setColor(0xfff1f5fa);
                float x=frame.cursorColumn()*cellWidth;
                canvas.drawRect(x,y,x+cellWidth,y+cellHeight,paint);
            }
            if(selecting) {
                for(int c=0;c<cols;c++)
                    backgroundColors[c]=selection.contains(selectionTop()+r,c)?0x8040bfd4:0;
                drawBackgroundRuns(canvas,cols,y);
            }
            for(int c=0;c<cols;c++) {
                int cp=historical?old.codepoint(back,r,c):frame.codepoint(r,c);
                int width=historical?old.width(back,r,c):frame.width(r,c);
                if(width==0 || (width==2 && c+1>=cols)) continue;
                int firstMark=historical?old.mark(back,r,c,0):frame.mark(r,c,0);
                int attrs=historical?old.attributes(back,r,c):frame.attributes(r,c);
                if((attrs&TerminalPalette.CONCEAL)!=0) continue;
                if(cp==' ' && firstMark==0 && (attrs&(TerminalPalette.UNDERLINE|TerminalPalette.STRIKE))==0) continue;
                if(!Character.isValidCodePoint(cp) || (cp>=0xd800 && cp<=0xdfff)) cp=0xfffd;
                int n=Character.toChars(cp,glyph,0);
                for(int k=0;k<NativeSession.MARK_LIMIT;k++) {
                    int mark=historical?old.mark(back,r,c,k):frame.mark(r,c,k);
                    if(mark==0) break;
                    if(Character.isValidCodePoint(mark) && !(mark>=0xd800 && mark<=0xdfff))
                        n+=Character.toChars(mark,glyph,n);
                }
                int fg=historical?old.foreground(back,r,c):frame.foreground(r,c);
                int bg=historical?old.background(back,r,c):frame.background(r,c);
                paint.setColor(solidCursor && r==frame.cursorRow() && c==frame.cursorColumn()?0xff010408:TerminalPalette.foreground(fg,bg,attrs));
                paint.setFakeBoldText((attrs&TerminalPalette.BOLD)!=0);
                paint.setTextSkewX((attrs&TerminalPalette.ITALIC)!=0?-.25f:0);
                paint.setUnderlineText((attrs&TerminalPalette.UNDERLINE)!=0);
                paint.setStrikeThruText((attrs&TerminalPalette.STRIKE)!=0);
                int glyphSave=canvas.save();
                canvas.clipRect(c*cellWidth,y,Math.min(cols,c+Math.max(1,Math.min(2,width)))*cellWidth,y+cellHeight);
                canvas.drawText(glyph,0,n,c*cellWidth,y+baseline,paint);
                canvas.restoreToCount(glyphSave);
            }
        }
        paint.setFakeBoldText(false);
        paint.setTextSkewX(0);
        paint.setUnderlineText(false);
        paint.setStrikeThruText(false);
        if(!blockCursor && !selecting && !historical && frame.cursorVisible() && frame.cursorRow()<rows && frame.cursorColumn()<cols) {
            paint.setColor(0xff50cddc);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            float x=frame.cursorColumn()*cellWidth,y=frame.cursorRow()*cellHeight;
            canvas.drawRect(x+.5f,y+.5f,x+cellWidth-.5f,y+cellHeight-.5f,paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if(selecting){
            int first=selection.first(),last=selection.last();
            float radius=handleRadius(frame);
            if(visibleHandle(first))drawSelectionHandle(canvas,handleX(viewportCell(first),false,frame),handleY(viewportCell(first),frame),radius,false);
            if(visibleHandle(last))drawSelectionHandle(canvas,handleX(viewportCell(last),true,frame),handleY(viewportCell(last),frame),radius,true);
        }
        canvas.restoreToCount(save);
    }
    private boolean send(byte[] bytes) {
        boolean accepted=session!=null && session.send(bytes);
        if(accepted) {
            if(scrollLocked) setScrollLocked(false);
            removeCallbacks(selectOnHold);
            if(browsing!=null || pendingHistory!=0 || selection!=null) resetHistory();
        }
        if(!accepted && rejection!=null) rejection.onInputRejected();
        return accepted;
    }
    private boolean auxiliaryCtrl,auxiliaryAlt,lockedCtrl,lockedAlt;
    private boolean scrollLocked,blockCursor;
    public void setBlockCursor(boolean value){blockCursor=value;invalidate();}
    public boolean blockCursor(){return blockCursor;}
    private int keyboardMode;
    public void setKeyboardMode(int value){
        if(value<0||value>2)throw new IllegalArgumentException("Invalid keyboard mode");
        keyboardMode=value;
    }
    public int keyboardMode(){return keyboardMode;}
    public void setTerminalMargin(int value){
        if(value<0||value>16)throw new IllegalArgumentException("Invalid margin");
        setPadding(dp(value),0,dp(value),0);clearSelection();requestDimensions();invalidate();
    }
    public boolean touchRequestsKeyboard(){
        return keyboardMode==0||(keyboardMode==1&&getResources().getConfiguration().keyboard==android.content.res.Configuration.KEYBOARD_NOKEYS);
    }
    public void openKeyboard(){
        requestFocus();
        InputMethodManager manager=(InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if(manager!=null)manager.showSoftInput(this,InputMethodManager.SHOW_IMPLICIT);
    }
    /** Freeze the visible live frame, not the PTY or its history. */
    public boolean scrollLocked() { return scrollLocked; }
    public void setScrollLocked(boolean value) {
        scrollLocked=value && session!=null && displayed!=null;
        if(!scrollLocked) {
            displayed=session==null?null:session.frame();
            resetHistory();
            schedule();
        }
        invalidate();
    }
    public void setAuxiliaryModifiers(boolean ctrl,boolean alt) {
        auxiliaryCtrl=ctrl;auxiliaryAlt=alt;
        if(!ctrl)lockedCtrl=false;
        if(!alt)lockedAlt=false;
    }
    public void lockAuxiliary(boolean ctrl) {
        if(ctrl){lockedCtrl=auxiliaryCtrl=!lockedCtrl;}
        else{lockedAlt=auxiliaryAlt=!lockedAlt;}
    }
    public boolean auxiliaryLocked(boolean ctrl){return ctrl?lockedCtrl:lockedAlt;}
    private void consumeAuxiliary(){setAuxiliaryModifiers(lockedCtrl,lockedAlt);}
    public boolean auxiliaryCtrl() { return auxiliaryCtrl; }
    public boolean auxiliaryAlt() { return auxiliaryAlt; }
    public boolean sendKey(TerminalInput.Key key) { return sendKey(key,false,false,false); }
    private boolean sendKey(TerminalInput.Key key,boolean shift,boolean alt,boolean ctrl) {
        SessionController.Frame current=session==null?null:session.frame();
        boolean accepted=send(TerminalInput.key(key,current!=null && current.applicationCursor(),shift,alt||auxiliaryAlt,ctrl||auxiliaryCtrl));
        if(accepted) consumeAuxiliary();
        return accepted;
    }
    public boolean sendText(CharSequence text) {
        try {
            if(auxiliaryCtrl || auxiliaryAlt) {
                String value=java.util.Objects.requireNonNull(text).toString();
                if(value.codePointCount(0,value.length())!=1) {
                    if(rejection!=null) rejection.onInputRejected();
                    return false;
                }
                byte[] bytes=TerminalInput.character(value.codePointAt(0),auxiliaryCtrl,auxiliaryAlt);
                boolean accepted=bytes.length>0 && send(bytes);
                if(accepted) consumeAuxiliary();
                return accepted;
            }
            return send(TerminalInput.text(text));
        }
        catch(IllegalArgumentException e) {
            if(rejection!=null) rejection.onInputRejected();
            return false;
        }
    }
    /** Explicit plain-text clipboard action. Never read clipboard in background. */
    public boolean pasteClipboard() {
        if(session==null || !hasFocus()) return false;
        try {
            ClipboardManager manager=(ClipboardManager)getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if(manager==null) return false;
            ClipData clip=manager.getPrimaryClip();
            if(clip==null || clip.getItemCount()!=1) return false;
            CharSequence raw=clip.getItemAt(0).getText();
            if(raw==null) return false;
            if(raw.length()>SessionController.INPUT_CAPACITY){showPasteError(TerminalInput.PasteError.INVALID_OR_TOO_LARGE);return false;}
            return requestPaste(raw.toString());
        }catch(SecurityException|IllegalStateException denied){return false;}
    }
    private void showPasteError(TerminalInput.PasteError reason){
        String message;
        switch(reason){
            case MODE_UNAVAILABLE: message="O programa atual não oferece colagem multilinha protegida. Nenhum texto foi enviado.";break;
            case UNSAFE_CONTROL: message="O texto contém caracteres de controle não permitidos. Nenhum texto foi enviado.";break;
            default: message="Texto inválido ou acima do limite de colagem (64 KiB, incluindo delimitadores).";break;
        }
        android.widget.Toast.makeText(getContext(),message,android.widget.Toast.LENGTH_SHORT).show();
    }
    private void dismissPaste(){if(pendingPaste!=null){pendingPaste.dismiss();pendingPaste=null;}}
    private boolean requestPaste(String text){
        if(session==null||!isAttachedToWindow()||pendingPaste!=null)return false;
        final SessionController owner=session;final long generation=sessionGeneration;
        try{
            SessionController.Frame f=owner.frame();
            TerminalInput.paste(text,f!=null&&f.bracketedPaste());
            if(text.indexOf('\n')>=0||text.indexOf('\r')>=0||text.indexOf('\t')>=0){
                int theme=getResources().getIdentifier("EliteDialogTheme","style",getContext().getPackageName());
                android.app.AlertDialog.Builder builder=theme==0?new android.app.AlertDialog.Builder(getContext()):new android.app.AlertDialog.Builder(getContext(),theme);
                pendingPaste=builder.setTitle("Confirmar colagem")
                    .setMessage("O conteúdo possui quebras de linha ou tabulações. Mesmo no modo de colagem protegido, o programa em execução pode interpretar comandos. Colar este conteúdo?")
                    .setNegativeButton("Cancelar",null)
                    .setPositiveButton("Colar",(dialog,which)->{if(session==owner&&sessionGeneration==generation&&isAttachedToWindow())pasteText(text);}).create();
                final android.app.AlertDialog dialog=pendingPaste;
                dialog.setOnDismissListener(d->{if(pendingPaste==dialog)pendingPaste=null;});
                dialog.show();return true;
            }
            return pasteText(text);
        }catch(TerminalInput.PasteException denied){showPasteError(denied.reason);return false;}
        catch(IllegalStateException denied){return false;}
    }
    private boolean imeText(CharSequence value){
        if(value==null)return false;
        String text=value.toString();
        if(text.isEmpty())return true;
        if(text.indexOf('\n')>=0||text.indexOf('\r')>=0||text.indexOf('\t')>=0)return requestPaste(text);
        for(int i=0;i<text.length();i++)if(Character.isISOControl(text.charAt(i)))return false;
        // IME clipboard commits may contain several characters. Do not apply
        // a latched auxiliary modifier to a whole pasted string.
        return text.codePointCount(0,text.length())>1?requestPaste(text):sendText(text);
    }
    private boolean pasteText(String text) {
        boolean accepted=false;
        try { accepted=session!=null && session.sendPaste(text); }
        catch(TerminalInput.PasteException denied) {showPasteError(denied.reason);return false;}
        if(accepted) {
            removeCallbacks(selectOnHold);
            if(browsing!=null || pendingHistory!=0 || selection!=null) resetHistory();
        } else if(rejection!=null) rejection.onInputRejected();
        return accepted;
    }
    private static char keypadCharacter(int code) {
        if(code>=KeyEvent.KEYCODE_NUMPAD_0 && code<=KeyEvent.KEYCODE_NUMPAD_9)
            return (char)('0'+code-KeyEvent.KEYCODE_NUMPAD_0);
        switch(code) {
            case KeyEvent.KEYCODE_NUMPAD_ADD: return '+';
            case KeyEvent.KEYCODE_NUMPAD_SUBTRACT: return '-';
            case KeyEvent.KEYCODE_NUMPAD_MULTIPLY: return '*';
            case KeyEvent.KEYCODE_NUMPAD_DIVIDE: return '/';
            case KeyEvent.KEYCODE_NUMPAD_DOT: return '.';
            case KeyEvent.KEYCODE_NUMPAD_COMMA: return ',';
            case KeyEvent.KEYCODE_NUMPAD_EQUALS: return '=';
            case KeyEvent.KEYCODE_NUMPAD_ENTER: return '\r';
            default: return 0;
        }
    }
    public boolean sendControl(int codepoint) {
        byte[] bytes=TerminalInput.character(codepoint,true,false);
        return bytes.length>0 && send(bytes);
    }
    @Override public boolean performClick() {
        super.performClick();
        requestFocus();
        if(touchRequestsKeyboard())openKeyboard();
        return true;
    }
    @Override protected void onFocusChanged(boolean gainFocus,int direction,android.graphics.Rect previous) {
        super.onFocusChanged(gainFocus,direction,previous);
        if(!gainFocus) {
            if(handledKeys!=null) handledKeys.clear();
        }
    }
    @Override public boolean onCheckIsTextEditor() { return true; }
    @Override public InputConnection onCreateInputConnection(EditorInfo out) {
        // This view streams terminal input; it is not an editable prose field.
        // Request literal key input, not sentence composition or correction.
        // Keep commitText/composition fallback for IMEs that use those callbacks.
        // Do not request a password variation or a private/incognito IME flag.
        out.inputType=InputType.TYPE_NULL;
        out.imeOptions=EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_ACTION_NONE;
        inputGeneration++;
        return new BaseInputConnection(this,true) {
            private final SessionController owner=session;
            private final long generation=inputGeneration;
            private String composing="";
            private boolean current() { return owner!=null && owner==session && generation==inputGeneration && isAttachedToWindow() && hasFocus(); }
            @Override public boolean setComposingText(CharSequence text,int newCursorPosition) {
                if(!current() || text==null || text.length()>SessionController.INPUT_CAPACITY) return false;
                composing=text.toString();
                return true;
            }
            @Override public boolean finishComposingText() {
                if(!current()) return false;
                if(composing.isEmpty()) return true;
                if(!imeText(composing)) return false;
                composing="";
                return true;
            }
            @Override public boolean commitText(CharSequence text,int newCursorPosition) {
                if(!current()||text==null)return false;
                // Some keyboards send Enter as one character rather than KEYCODE_ENTER.
                // Explicit clipboard actions always use requestPaste, even for one newline.
                if(text.toString().equals("\n")||text.toString().equals("\r"))return finishForEnter()&&sendKey(TerminalInput.Key.ENTER);
                if(!imeText(text)) return false;
                composing="";
                return true;
            }
            @Override public CharSequence getTextBeforeCursor(int length,int flags){
                if(!current()||length<=0)return "";
                int start=Math.max(0,composing.length()-length);
                if(start>0&&start<composing.length()&&Character.isLowSurrogate(composing.charAt(start)))start++;
                return composing.substring(start);
            }
            @Override public CharSequence getTextAfterCursor(int length,int flags){return "";}
            @Override public CharSequence getSelectedText(int flags){return null;}
            @Override public boolean deleteSurroundingText(int before,int after) {
                if(!current() || after!=0 || before<0 || before>1024) return false;
                if(before==0) return true;
                if(!composing.isEmpty()) {
                    int end=Math.max(0,composing.length()-before);
                    if(end>0 && Character.isHighSurrogate(composing.charAt(end-1))) end--;
                    composing=composing.substring(0,end);
                    return true;
                }
                return send(TerminalInput.backspaces(before));
            }
            @Override public boolean deleteSurroundingTextInCodePoints(int before,int after) {
                if(!current() || after!=0 || before<0 || before>1024) return false;
                if(before==0) return true;
                if(!composing.isEmpty()) {
                    int count=composing.codePointCount(0,composing.length());
                    int end=composing.offsetByCodePoints(0,Math.max(0,count-before));
                    composing=composing.substring(0,end);
                    return true;
                }
                return send(TerminalInput.backspaces(before));
            }
            @Override public boolean performContextMenuAction(int id){
                if(!current())return false;
                if(id==android.R.id.paste||id==android.R.id.pasteAsPlainText){composing="";return pasteClipboard();}
                if(id==android.R.id.copy)return copySelection();
                if(id==android.R.id.selectAll){if(!selectionValid()&&!beginSelection(getPaddingLeft(),getPaddingTop()))return false;selectAllAvailable();return true;}
                return false;
            }
            private boolean finishForEnter(){
                return current()&&pendingPaste==null&&finishComposingText()&&pendingPaste==null;
            }
            @Override public boolean sendKeyEvent(KeyEvent event) {
                if(!current())return false;
                int code=event.getKeyCode();
                if(event.getAction()==KeyEvent.ACTION_DOWN){
                    if((code==KeyEvent.KEYCODE_ENTER||code==KeyEvent.KEYCODE_NUMPAD_ENTER)&&!finishForEnter())return false;
                    return onKeyDown(code,event);
                }
                return event.getAction()==KeyEvent.ACTION_UP&&onKeyUp(code,event);
            }
            @Override public boolean performEditorAction(int action) {
                return finishForEnter()&&sendKey(TerminalInput.Key.ENTER);
            }
        };
    }
    private final java.util.HashSet<Integer> handledKeys=new java.util.HashSet<>();
    @Override public boolean onKeyUp(int code,KeyEvent event) {
        return handledKeys.remove(code) || super.onKeyUp(code,event);
    }
    @Override public boolean onKeyDown(int code,KeyEvent event) {
        if(code==KeyEvent.KEYCODE_V && event.isCtrlPressed() && event.isShiftPressed()) {
            if(event.getRepeatCount()==0) pasteClipboard();
            handledKeys.add(code);
            return true;
        }
        if(code==KeyEvent.KEYCODE_C && event.isCtrlPressed() && event.isShiftPressed()) {
            if(copySelection()) { handledKeys.add(code); return true; }
            return super.onKeyDown(code,event);
        }
        if(code==KeyEvent.KEYCODE_ESCAPE && selection!=null) {
            clearSelection(); handledKeys.add(code); return true;
        }
        SessionController.Frame current=session==null?null:session.frame();
        char keypad=keypadCharacter(code);
        if(keypad!=0 && current!=null && current.applicationKeypad() &&
            !event.isCtrlPressed() && !event.isAltPressed() && !event.isShiftPressed()) {
            handledKeys.add(code);
            send(TerminalInput.keypad(keypad,true,false));
            return true;
        }
        TerminalInput.Key key=null;
        switch(code) {
            case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER: key=TerminalInput.Key.ENTER; break;
            case KeyEvent.KEYCODE_DEL: key=TerminalInput.Key.BACKSPACE; break;
            case KeyEvent.KEYCODE_FORWARD_DEL: key=TerminalInput.Key.DELETE; break;
            case KeyEvent.KEYCODE_TAB: key=TerminalInput.Key.TAB; break;
            case KeyEvent.KEYCODE_ESCAPE: key=TerminalInput.Key.ESCAPE; break;
            case KeyEvent.KEYCODE_DPAD_UP: key=TerminalInput.Key.UP; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: key=TerminalInput.Key.DOWN; break;
            case KeyEvent.KEYCODE_DPAD_LEFT: key=TerminalInput.Key.LEFT; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: key=TerminalInput.Key.RIGHT; break;
            case KeyEvent.KEYCODE_MOVE_HOME: key=TerminalInput.Key.HOME; break;
            case KeyEvent.KEYCODE_MOVE_END: key=TerminalInput.Key.END; break;
            case KeyEvent.KEYCODE_PAGE_UP: key=TerminalInput.Key.PAGE_UP; break;
            case KeyEvent.KEYCODE_PAGE_DOWN: key=TerminalInput.Key.PAGE_DOWN; break;
            case KeyEvent.KEYCODE_INSERT: key=TerminalInput.Key.INSERT; break;
            case KeyEvent.KEYCODE_F1: key=TerminalInput.Key.F1; break;
            case KeyEvent.KEYCODE_F2: key=TerminalInput.Key.F2; break;
            case KeyEvent.KEYCODE_F3: key=TerminalInput.Key.F3; break;
            case KeyEvent.KEYCODE_F4: key=TerminalInput.Key.F4; break;
            case KeyEvent.KEYCODE_F5: key=TerminalInput.Key.F5; break;
            case KeyEvent.KEYCODE_F6: key=TerminalInput.Key.F6; break;
            case KeyEvent.KEYCODE_F7: key=TerminalInput.Key.F7; break;
            case KeyEvent.KEYCODE_F8: key=TerminalInput.Key.F8; break;
            case KeyEvent.KEYCODE_F9: key=TerminalInput.Key.F9; break;
            case KeyEvent.KEYCODE_F10: key=TerminalInput.Key.F10; break;
            case KeyEvent.KEYCODE_F11: key=TerminalInput.Key.F11; break;
            case KeyEvent.KEYCODE_F12: key=TerminalInput.Key.F12; break;
            default: break;
        }
        if(key!=null) { handledKeys.add(code); sendKey(key,event.isShiftPressed(),event.isAltPressed(),event.isCtrlPressed()); return true; }
        int cp=event.getUnicodeChar(event.getMetaState()&~(KeyEvent.META_CTRL_MASK|KeyEvent.META_ALT_MASK));
        if(cp>0 && Character.isValidCodePoint(cp) && !(cp>=0xd800 && cp<=0xdfff)) {
            byte[] bytes=TerminalInput.character(cp,event.isCtrlPressed()||auxiliaryCtrl,event.isAltPressed()||auxiliaryAlt);
            if(bytes.length!=0) {
                handledKeys.add(code);
                if(send(bytes)) consumeAuxiliary();
                return true;
            }
        }
        return super.onKeyDown(code,event);
    }
}
