package com.bubsgarage.pocketpacket;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the whole UI as a fixed 44-column character grid, like the HRL DOS screens.
 * Box-drawing and block characters are drawn as geometry so they join across cells.
 */
final class TermView extends View {

    static final int COLS = 44;

    interface Tap {
        void onTap(int col);
    }

    static final class Span {
        final String text;
        final int tok;
        final boolean bold;
        final boolean inv;
        final int rgb;   // used when tok < 0 (literal colour, e.g. theme swatches)

        Span(String text, int tok, boolean bold, boolean inv) {
            this(text, tok, bold, inv, 0);
        }

        Span(String text, int tok, boolean bold, boolean inv, int rgb) {
            this.text = text;
            this.tok = tok;
            this.bold = bold;
            this.inv = inv;
            this.rgb = rgb;
        }
    }

    static final class Row {
        final List<Span> spans = new ArrayList<>();
        Tap tap;
        int pressFrom = 0;
        int pressTo = COLS;
        int pressTok = HrlTheme.SEC0;

        Row add(String t, int tok) {
            return add(t, tok, true, false);
        }

        Row add(String t, int tok, boolean bold) {
            return add(t, tok, bold, false);
        }

        Row add(String t, int tok, boolean bold, boolean inv) {
            spans.add(new Span(t, tok, bold, inv));
            return this;
        }

        Row addRgb(String t, int rgb) {
            spans.add(new Span(t, -1, true, false, rgb));
            return this;
        }

        Row noPress() {
            pressFrom = 0;
            pressTo = 0;
            return this;
        }

        int length() {
            int n = 0;
            for (Span s : spans) n += s.text.length();
            return n;
        }
    }

    static final class Img {
        final Bitmap bmp;
        final int col, row, wCols, hRows;
        float reveal = 1f;

        Img(Bitmap bmp, int col, int row, int wCols, int hRows) {
            this.bmp = bmp;
            this.col = col;
            this.row = row;
            this.wCols = wCols;
            this.hRows = hRows;
        }
    }

    private List<Row> rows = new ArrayList<>();
    private List<Img> imgs = new ArrayList<>();
    private HrlTheme theme;
    private boolean crt;
    private int minRows = 0;

    private final Typeface regular;
    private final Typeface bold;
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint();
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final float maxTextPx;

    private float charW = 10f, lineH = 20f, baseline = 16f, offX = 0f;
    private int pressed = -1;

    TermView(Context c, Typeface regular, Typeface bold) {
        super(c);
        this.regular = regular;
        this.bold = bold;
        maxTextPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20,
                getResources().getDisplayMetrics());
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        setBackgroundColor(Color.BLACK);
    }

    void setTheme(HrlTheme t, boolean crt) {
        this.theme = t;
        this.crt = crt;
        invalidate();
    }

    void setContent(List<Row> newRows, List<Img> newImgs) {
        boolean resize = newRows.size() != rows.size();
        rows = newRows;
        imgs = newImgs != null ? newImgs : new ArrayList<>();
        if (pressed >= rows.size()) pressed = -1;
        if (resize) requestLayout();
        invalidate();
    }

    void setMinRows(int n) {
        if (n != minRows) {
            minRows = n;
            requestLayout();
        }
    }

    float lineHeight() {
        return lineH;
    }

    private void computeMetrics(int width) {
        text.setTypeface(bold);
        text.setTextSize(100f);
        float adv = text.measureText("M");
        float size = 100f * (width / (float) COLS) / adv;
        if (size > maxTextPx) size = maxTextPx;
        text.setTextSize(size);
        charW = text.measureText("M");
        Paint.FontMetrics fm = text.getFontMetrics();
        lineH = (float) Math.ceil(fm.descent - fm.ascent);
        baseline = -fm.ascent;
        offX = (width - charW * COLS) / 2f;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        computeMetrics(w);
        int n = Math.max(rows.size(), minRows);
        setMeasuredDimension(w, (int) Math.ceil(n * lineH));
    }

    @Override
    protected void onDraw(Canvas c) {
        if (theme == null) return;
        // Only draw rows inside the visible area (the packet log can be hundreds of rows long).
        android.graphics.Rect clip = c.getClipBounds();
        int first = Math.max(0, (int) (clip.top / lineH) - 1);
        int last = Math.min(rows.size() - 1, (int) (clip.bottom / lineH) + 1);
        for (int r = first; r <= last; r++) {
            Row row = rows.get(r);
            float y = r * lineH;
            boolean rowPressed = r == pressed;
            int col = 0;
            for (Span s : row.spans) {
                for (int i = 0; i < s.text.length(); i++, col++) {
                    char ch = s.text.charAt(i);
                    float x = offX + col * charW;
                    boolean pressHere = rowPressed && col >= row.pressFrom && col < row.pressTo;
                    int fg;
                    if (pressHere || s.inv) {
                        fill.setColor(pressHere ? theme.color(row.pressTok) : colorOf(s));
                        c.drawRect(x, y, x + charW + 0.6f, y + lineH + 0.6f, fill);
                        fg = Color.BLACK;
                    } else {
                        fg = colorOf(s);
                        if (crt && (r % 2 == 1)) fg = (fg & 0x00FFFFFF) | (140 << 24);
                    }
                    if (ch == ' ') continue;
                    if (!drawBox(c, ch, x, y, fg)) {
                        text.setTypeface(s.bold || pressHere || s.inv ? bold : regular);
                        text.setColor(fg);
                        c.drawText(String.valueOf(ch), x, y + baseline, text);
                    }
                }
            }
        }
        for (Img im : imgs) drawImg(c, im);
    }

    private int colorOf(Span s) {
        return s.tok < 0 ? s.rgb : theme.color(s.tok);
    }

    private void drawImg(Canvas c, Img im) {
        if (im.bmp == null) return;
        float bx = offX + im.col * charW, by = im.row * lineH;
        float bw = im.wCols * charW, bh = im.hRows * lineH;
        float s = Math.min(bw / im.bmp.getWidth(), bh / im.bmp.getHeight());
        float dw = im.bmp.getWidth() * s, dh = im.bmp.getHeight() * s;
        float ox = bx + (bw - dw) / 2f, oy = by + (bh - dh) / 2f;
        rect.set(ox, oy, ox + dw, oy + dh);
        c.save();
        c.clipRect(ox, oy, ox + dw, oy + dh * im.reveal);
        c.drawBitmap(im.bmp, null, rect, bmpPaint);
        c.restore();
    }

    // ---------------------------------------------------------------- box drawing

    private void hl(Canvas c, float x0, float x1, float yy, float t) {
        c.drawRect(x0, yy - t / 2f, x1, yy + t / 2f, fill);
    }

    private void vl(Canvas c, float y0, float y1, float xx, float t) {
        c.drawRect(xx - t / 2f, y0, xx + t / 2f, y1, fill);
    }

    private boolean drawBox(Canvas c, char ch, float x, float y, int color) {
        float w = charW, h = lineH;
        float cx = x + w / 2f, cy = y + h / 2f, R = x + w + 0.6f, B = y + h + 0.6f;
        float t = Math.max(2f, w * 0.12f);
        float g = t * 1.2f;
        fill.setColor(color);
        switch (ch) {
            case '─':
                hl(c, x, R, cy, t);
                return true;
            case '│':
                vl(c, y, B, cx, t);
                return true;
            case '═':
                hl(c, x, R, cy - g, t);
                hl(c, x, R, cy + g, t);
                return true;
            case '║':
                vl(c, y, B, cx - g, t);
                vl(c, y, B, cx + g, t);
                return true;
            case '╭':
            case '╮':
            case '╰':
            case '╯': {
                boolean right = ch == '╭' || ch == '╰';
                boolean down = ch == '╭' || ch == '╮';
                float r = Math.min(w, h) * 0.5f;
                if (right) hl(c, cx + r, R, cy, t);
                else hl(c, x, cx - r, cy, t);
                if (down) vl(c, cy + r, B, cx, t);
                else vl(c, y, cy - r, cx, t);
                float ax = right ? cx + r : cx - r;
                float ay = down ? cy + r : cy - r;
                float start;
                if (right && down) start = 180f;
                else if (down) start = 270f;
                else if (right) start = 90f;
                else start = 0f;
                stroke.setColor(color);
                stroke.setStrokeWidth(t);
                rect.set(ax - r, ay - r, ax + r, ay + r);
                c.drawArc(rect, start, 90f, false, stroke);
                return true;
            }
            case '╔':
            case '╗':
            case '╚':
            case '╝': {
                boolean right = ch == '╔' || ch == '╚';
                boolean down = ch == '╔' || ch == '╗';
                int sx = right ? 1 : -1, sy = down ? 1 : -1;
                float[] offs = {-g, g};
                for (float off : offs) {
                    float px = cx - sx * off, py = cy - sy * off;
                    if (right) hl(c, px - t / 2f, R, py, t);
                    else hl(c, x, px + t / 2f, py, t);
                    if (down) vl(c, py - t / 2f, B, px, t);
                    else vl(c, y, py + t / 2f, px, t);
                }
                return true;
            }
            case '╡':
                vl(c, y, B, cx, t);
                hl(c, x, cx, cy - g, t);
                hl(c, x, cx, cy + g, t);
                return true;
            case '╞':
                vl(c, y, B, cx, t);
                hl(c, cx, R, cy - g, t);
                hl(c, cx, R, cy + g, t);
                return true;
            case '█':
                c.drawRect(x, y, R, B, fill);
                return true;
            case '▀':
                c.drawRect(x, y, R, cy, fill);
                return true;
            case '▄':
                c.drawRect(x, cy, R, B, fill);
                return true;
            case '▰':
                c.drawRect(x + w * 0.1f, cy - h * 0.18f, x + w * 0.9f, cy + h * 0.18f, fill);
                return true;
            default:
                return false;
        }
    }

    // ---------------------------------------------------------------- touch

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int r = lineH > 0 ? (int) (e.getY() / lineH) : -1;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (r >= 0 && r < rows.size() && rows.get(r).tap != null) {
                    pressed = r;
                    invalidate();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
                if (pressed >= 0) {
                    final int p = pressed;
                    if (r == p && p < rows.size() && rows.get(p).tap != null) {
                        final Tap tap = rows.get(p).tap;
                        final int col = (int) ((e.getX() - offX) / charW);
                        // keep the inverse highlight visible briefly, like the DOS cursor
                        postDelayed(() -> {
                            pressed = -1;
                            invalidate();
                            tap.onTap(col);
                        }, 90);
                    } else {
                        pressed = -1;
                        invalidate();
                    }
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressed = -1;
                invalidate();
                return true;
            default:
                return pressed >= 0;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
