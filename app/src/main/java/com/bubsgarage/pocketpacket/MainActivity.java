package com.bubsgarage.pocketpacket;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;

import com.bubsgarage.pocketpacket.core.Aprs;
import com.bubsgarage.pocketpacket.core.UpdateCheck;
import com.bubsgarage.pocketpacket.core.UpdateDownload;
import com.bubsgarage.pocketpacket.core.AprsLink;
import com.bubsgarage.pocketpacket.core.AprsMessenger;
import com.bubsgarage.pocketpacket.core.AprsRegions;
import com.bubsgarage.pocketpacket.core.AprsStations;
import com.bubsgarage.pocketpacket.core.Ax25Frame;
import com.bubsgarage.pocketpacket.core.BackupKeys;
import com.bubsgarage.pocketpacket.core.GatewayList;
import com.bubsgarage.pocketpacket.core.HeardList;
import com.bubsgarage.pocketpacket.core.HrlBackup;
import com.bubsgarage.pocketpacket.core.Lzhuf;
import com.bubsgarage.pocketpacket.core.NodeList;
import com.bubsgarage.pocketpacket.core.WlMailbox;
import com.bubsgarage.pocketpacket.core.WlMessage;
import com.bubsgarage.pocketpacket.core.Ax25Link;
import com.bubsgarage.pocketpacket.core.TermSession;
import com.bubsgarage.pocketpacket.core.WxRequest;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.bubsgarage.pocketpacket.HrlTheme.ALERT;
import static com.bubsgarage.pocketpacket.HrlTheme.DIM;
import static com.bubsgarage.pocketpacket.HrlTheme.FRAME;
import static com.bubsgarage.pocketpacket.HrlTheme.HOT;
import static com.bubsgarage.pocketpacket.HrlTheme.LOGO0;
import static com.bubsgarage.pocketpacket.HrlTheme.LOGO1;
import static com.bubsgarage.pocketpacket.HrlTheme.LOGO2;
import static com.bubsgarage.pocketpacket.HrlTheme.LOGO3;
import static com.bubsgarage.pocketpacket.HrlTheme.LOGO4;
import static com.bubsgarage.pocketpacket.HrlTheme.SEC0;
import static com.bubsgarage.pocketpacket.HrlTheme.STN;
import static com.bubsgarage.pocketpacket.HrlTheme.SUB;

/**
 * PocketPacket's screens, drawn on the HRL 44-column grid (TermView) in the same
 * style as APRS2TAK and Go Bag Command.
 */
public class MainActivity extends Activity implements PacketMonitor.Listener, WinlinkEngine.Listener {

    static final String PREFS = "pocketpacket";
    static final String KEY_CALL = "call";
    static final String KEY_THEME = "theme";
    static final String KEY_CRT = "crt";
    static final String KEY_MINE = "mineOnly";
    static final String KEY_TERMCALL = "termCall";
    static final String KEY_PTT = "ptt";              // "rts" or "vox"
    static final String KEY_TXDELAY = "txDelay";
    static final String KEY_TXLEVEL = "txLevel";
    static final String KEY_TXTAIL = "txTail";
    static final String KEY_RXSRC = "rxSource";
    static final int[] TXTAIL_STEPS = {20, 30, 40, 60, 80, 100, 150, 200};
    static final String KEY_STATIONS = "stations";
    static final String KEY_HEARD_WIN = "heardWindow";   // HEARD list time window, ms (0 = all kept)
    private static final long[] HEARD_WINDOWS = {15 * 60_000L, 3600_000L, 6 * 3600_000L, 24 * 3600_000L, 0};
    static final String KEY_ROUTES = "routes";
    static final String KEY_LINK = "link";          // "digirig" or "bt"
    static final String KEY_BTADDR = "btAddr";
    static final String KEY_BTNAME = "btName";
    static final String KEY_BTLE = "btLe";              // it came from the BLE scan
    static final String KEY_BT_KEEP = "btKeep";    // stay on the Bluetooth radio after the app is swiped away
    static final String KEY_MSGCMD = "msgCmd";
    static final String DEFAULT_ROUTES =
            "# NAME: FIRST STATION > hop > hop > ...   (each hop is typed at the node before it)\n"
            + "# Example:  FAR BBS: MYNODE > c 1 nodeb s > c farbbs s > bbs\n";
    static final int[] TXDELAY_STEPS = {100, 150, 200, 250, 300, 350, 400, 500, 600, 800};
    static final String DEFAULT_STATIONS = "# One per line:  CALL  [via DIGI,...]  [# note]\n";

    static final String GITHUB = "https://github.com/BubsGarage";
    static final String REPO = "BubsGarage/PocketPacket";

    // update check (GitHub releases)
    static final String KEY_AUTOCORRECT = "autocorrect"; // keyboard autocorrect/suggestions in the terminal (default off)
    static final String KEY_UPD_AUTO = "updAuto";       // check once a day when the app opens (default on)
    static final String KEY_UPD_LAST = "updLast";       // when we last asked GitHub (ms)
    static final String KEY_UPD_VER = "updVer";         // newest version GitHub has ("1.1")
    static final String KEY_UPD_APK = "updApk";         // its APK download link
    static final String KEY_UPD_PAGE = "updPage";       // its release page
    static final String KEY_UPD_NOTES = "updNotes";     // its release notes
    static final String KEY_FOLD = "fold";              // + section letter: folded up on the main screen
    static final String KEY_UPD_SKIP = "updSkip";       // "Not now" hides the main-screen banner for this version
    private static final long UPD_EVERY = 24L * 3600 * 1000;
    private boolean updChecking = false;
    // in-app update download: the app fetches the APK itself, then hands it to Android's installer
    private static final int DL_IDLE = 0, DL_RUNNING = 1, DL_READY = 2, DL_FAILED = 3;
    private int dlState = DL_IDLE;
    private String dlVer = "";
    private long dlDone = 0, dlTotal = -1, dlLastDraw = 0;
    private String dlError = "";
    private File dlFile = null;
    private AtomicBoolean dlCancel = null;
    private boolean installPending = false;     // waiting for "Allow from this source"

    private static final int REQ_START = 1, REQ_NOTIF = 2, REQ_BT = 3, REQ_BTSCAN = 4, REQ_LOC = 5, REQ_FIND = 8;
    private static final int REQ_BACKUP = 9, REQ_RESTORE = 10;    // the file for moving to a new phone
    private static final int REQ_WL_PHOTO = 6, REQ_WL_FILE = 7;     // picking a Winlink attachment
    private static final int COLS = TermView.COLS;
    private static final int W = COLS - 4;           // usable width inside a ║ frame ║
    private static final int LOG_ENTRIES = 150;      // how many frames the log screen draws

    private static final int ST_OK = 0, ST_FAIL = 1, ST_INFO = 2, ST_UNKNOWN = 3;

    private static boolean booted = false;            // boot splash once per app start

    private SharedPreferences prefs;
    private HrlTheme theme;
    private boolean crt;
    private Typeface regular, bold;
    private TermView body, footer;
    private LinearLayout inputBar;
    private TermView quickKeys;
    private TextView promptView;
    private EditText input;
    private LinearLayout inputRow;
    private int lastSessionVersion = -1;
    private ScrollView scroll;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> stack = new ArrayDeque<>();
    private String screen = "main";
    private int mainScroll = 0;                       // where the main screen was when we left it

    private String message = "";
    private int messageTok = HOT;
    private long messageUntil = 0;

    private int level = -1;
    private boolean clipping;
    private long lastLevelDraw;

    // boot animation state
    private boolean booting = false;
    private int bootPhase = 0;
    private TermView.Img splashImg;
    private final List<String> biosText = new ArrayList<>();
    private final List<String> biosTag = new ArrayList<>();
    private final List<Integer> biosTagTok = new ArrayList<>();
    private int typed = 0;

    // ================================================================ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        theme = HrlTheme.byName(prefs.getString(KEY_THEME, HrlTheme.DEFAULT));
        crt = prefs.getBoolean(KEY_CRT, false);
        try {
            regular = getResources().getFont(R.font.dejavu_sans_mono);
            bold = getResources().getFont(R.font.dejavu_sans_mono_bold);
        } catch (Exception e) {
            regular = Typeface.MONOSPACE;
            bold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
        }
        Logos.load(this);

        Window win = getWindow();
        win.setBackgroundDrawable(new ColorDrawable(Color.BLACK));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackgroundColor(Color.BLACK);
        body = new TermView(this, regular, bold);
        scroll.addView(body, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        footer = new TermView(this, regular, bold);
        buildInputBar();

        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(inputBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);

        // Draw edge to edge with padding for the status / navigation bars.
        root.setOnApplyWindowInsetsListener((v, in) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = in.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = in.getInsets(WindowInsets.Type.ime());
                v.setPadding(b.left, b.top, b.right, Math.max(b.bottom, ime.bottom));   // keyboard pushes the screen up
                if ((screen.equals("term") || screen.startsWith("chat:")) && ime.bottom > 0) scrollToBottom();
                return WindowInsets.CONSUMED;
            }
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                    in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });

        applyRadioSettings();
        applyAprsSettings();

        String chat = getIntent() == null ? null : getIntent().getStringExtra(AprsEngine.EXTRA_CHAT);
        boolean inbox = getIntent() != null && getIntent().getBooleanExtra(WinlinkEngine.EXTRA_INBOX, false);
        if (chat != null) {
            booted = true;            // straight to the conversation from the notification
            openChat(chat);
        } else if (inbox) {
            booted = true;
            openInbox();
        } else if (getIntent() != null && getIntent().getBooleanExtra(CommanderHost.EXTRA_TERM, false)) {
            booted = true;
            openTerm();
        } else if (!booted) {
            booted = true;
            startBoot();
        } else {
            render(true);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String chat = intent.getStringExtra(AprsEngine.EXTRA_CHAT);
        boolean inbox = intent.getBooleanExtra(WinlinkEngine.EXTRA_INBOX, false);
        boolean term = intent.getBooleanExtra(CommanderHost.EXTRA_TERM, false);
        if (chat != null || inbox || term) {
            if (booting) {
                booting = false;
                handler.removeCallbacks(bootTick);
            }
            if (chat != null) openChat(chat);
            else if (inbox) openInbox();
            else openTerm();
        }
    }

    /** The terminal, from PocketCommander's widget. */
    private void openTerm() {
        stack.clear();
        screen = "main";
        go("term");
    }

    private void openInbox() {
        stack.clear();
        stack.push("main");
        screen = "wlbox:" + WlMailbox.INBOX;
        render(true);
    }

    private void openChat(String other) {
        stack.clear();
        stack.push("main");
        stack.push("aprsmsg");
        screen = "chat:" + other;
        render(true);
        scrollToBottom();
    }

    @Override
    public void onAprs() {
        if (booting) return;
        if (screen.equals("aprs") || screen.startsWith("aprsst:") || screen.equals("aprsmsg") || screen.equals("wx") || screen.startsWith("wlaprs")) {
            render(false);
        } else if (screen.startsWith("chat:")) {
            boolean atBottom = isAtBottom();
            render(false);
            if (atBottom) scrollToBottom();
        } else if (screen.equals("main")) {
            long now = System.currentTimeMillis();
            if (now - lastLevelDraw > 180) {
                lastLevelDraw = now;
                render(false);
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (booting) {
            finishBoot();
        } else if (!stack.isEmpty()) {
            screen = stack.pop();
            render(true);
            if (screen.equals("main")) scroll.post(() -> scroll.scrollTo(0, mainScroll));
        } else if (screen.equals("setup")) {
            screen = "main";                 // skip the guide for now (it's in CONFIG 7)
            render(true);
        } else {
            super.onBackPressed();
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!booting) {
                if (screen.equals("main") || screen.equals("check") || screen.equals("setup")) render(false);
                else if (screen.equals("term") || screen.startsWith("chat:")) {
                    boolean atBottom = isAtBottom();
                    render(false);
                    if (atBottom) scrollToBottom();
                }
                else if (screen.equals("aprs") || screen.startsWith("aprsst:") || screen.equals("aprsmsg") || screen.equals("wx") || screen.startsWith("wlaprs")) {
                    render(false);
                }
                else if (screen.equals("heard") || screen.startsWith("heardst:")) {
                    render(false);
                }
                else if (screen.equals("wllog") && wl().busy()) {
                    boolean atBottom = isAtBottom();
                    render(false);
                    if (atBottom) scrollToBottom();
                }
                else if (screen.equals("log") || screen.startsWith("help:") || screen.equals("themes")) {
                    refreshHeaderOnly();
                }
                renderFooter();
                if (PacketMonitor.get().aprs.hold) {     // switched from the widget and not confirmed there
                    RadioSetup.hold(MainActivity.this, false);
                    frequencyReminder(aprsMode());
                } else {
                    checkAprsRegion();
                }
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        PacketMonitor.get().setListener(this);
        wl().setListener(this);
        RadioHandoff.setScreen(t -> {
            showMessage(t, ALERT);
            if (!booting) render(false);
        });
        IntentFilter usbF = new IntentFilter(UsbPtt.ACTION_PERMISSION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, usbF, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(usbReceiver, usbF);
        if (!booting) render(false);
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 1000);
        if (prefs.getBoolean(KEY_UPD_AUTO, true)
                && System.currentTimeMillis() - prefs.getLong(KEY_UPD_LAST, 0) > UPD_EVERY) checkForUpdates(false);
        if (installPending && dlState == DL_READY) {
            // back from Android's "Install unknown apps" screen
            if (getPackageManager().canRequestPackageInstalls()) {
                installUpdate();
            } else {
                installPending = false;
                showMessage("Installing isn't allowed yet. Tap Install to try again.", ALERT);
            }
        }
        if (dlState == DL_IDLE && updateVersion().isEmpty()) clearUpdateFiles();   // tidy up after updating
    }

    @Override
    protected void onPause() {
        stopLocating();
        RadioHandoff.setScreen(null);
        PacketMonitor.get().setListener(null);
        PacketMonitor.get().saveHeard(true);
        CommanderLink.push(this);
        wl().setListener(null);
        try {
            unregisterReceiver(usbReceiver);
        } catch (Exception ignored) {
        }
        handler.removeCallbacks(tick);
        super.onPause();
    }

    // ================================================================ monitor events

    @Override
    public void onFrame(PacketMonitor.Entry e) {
        if (booting) return;
        if (screen.equals("log")) {
            if (!showInLog(e)) return;
            boolean atBottom = isAtBottom();
            render(false);
            if (atBottom) scrollToBottom();
        } else if (screen.equals("main")) {
            render(false);
        }
    }

    @Override
    public void onLevel(int percent, boolean clip) {
        level = percent;
        clipping = clip;
        long now = System.currentTimeMillis();
        if (!booting && screen.equals("main") && now - lastLevelDraw > 180) {
            lastLevelDraw = now;
            render(false);
        }
    }

    @Override
    public void onTerminal() {
        if (booting) return;
        if (screen.equals("term")) {
            boolean atBottom = isAtBottom();
            render(false);
            if (atBottom) scrollToBottom();
        } else if (screen.equals("main")) {
            long now = System.currentTimeMillis();
            if (now - lastLevelDraw > 180) {
                lastLevelDraw = now;
                render(false);
            }
        }
    }

    @Override
    public void onTx(boolean on) {
        if (!booting && (screen.equals("term") || screen.equals("main"))) {
            boolean atBottom = isAtBottom();
            render(false);
            if (atBottom && screen.equals("term")) scrollToBottom();
        }
    }

    @Override
    public void onNotice(String text, boolean bad) {
        showMessage(text, bad ? ALERT : HOT);
        if (!booting) render(false);
    }

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            boolean ok = UsbPtt.hasPermission(MainActivity.this);
            showMessage(ok ? "USB access for PTT allowed. Try again." : "No USB access: PTT won't work", ok ? HOT : ALERT);
            render(false);
        }
    };

    @Override
    public void onStatus(String status, boolean running) {
        if (!running) {
            level = -1;
            MonitorService.stop(this);
            if (!status.equals("Stopped") && !status.equals("stopped")) showMessage(status, ALERT);
            if (status.startsWith("Classic Bluetooth didn't") || status.startsWith("BLE ")) RadioHandoff.offerAppSettings(this, status);
        }
        if (!booting) render(false);
    }

    // ================================================================ navigation and drawing

    private void go(String s) {
        if (screen.equals("main")) mainScroll = scroll.getScrollY();
        stack.push(screen);
        screen = s;
        render(true);
        if (s.equals("log") || s.equals("term") || s.startsWith("chat:") || s.equals("wllog")) scrollToBottom();
    }

    private void render(boolean toTop) {
        List<TermView.Row> rows = new ArrayList<>();
        List<TermView.Img> imgs = new ArrayList<>();
        if (screen.equals("main")) buildMain(rows, imgs);
        else if (screen.equals("log")) buildLog(rows, imgs);
        else if (screen.equals("themes")) buildThemes(rows, imgs);
        else if (screen.equals("check")) buildCheck(rows, imgs);
        else if (screen.equals("term")) buildTerm(rows, imgs);
        else if (screen.equals("stations")) buildStations(rows, imgs);
        else if (screen.equals("gateways")) buildGateways(rows, imgs);
        else if (screen.equals("gwfind")) buildGwFind(rows, imgs);
        else if (screen.equals("gwfreq")) buildGwFreq(rows, imgs);
        else if (screen.startsWith("gw:")) buildGwDetail(rows, imgs, screen.substring(3));
        else if (screen.equals("ndfind")) buildNodeFind(rows, imgs);
        else if (screen.equals("ndfreq")) buildNodeFreq(rows, imgs);
        else if (screen.startsWith("nd:")) buildNodeDetail(rows, imgs, screen.substring(3));
        else if (screen.equals("heard")) buildHeard(rows, imgs);
        else if (screen.startsWith("heardst:")) buildHeardStation(rows, imgs, screen.substring(8));
        else if (screen.equals("routes")) buildRoutes(rows, imgs);
        else if (screen.equals("btpick")) buildBtPick(rows, imgs);
        else if (screen.equals("logs")) buildLogs(rows, imgs);
        else if (screen.startsWith("logview:")) buildLogView(rows, imgs, screen.substring(8));
        else if (screen.equals("aprs")) buildAprs(rows, imgs);
        else if (screen.startsWith("aprsst:")) buildAprsStation(rows, imgs, screen.substring(7));
        else if (screen.equals("aprsmsg")) buildAprsMessages(rows, imgs);
        else if (screen.equals("wx")) buildWeather(rows, imgs);
        else if (screen.startsWith("chat:")) buildChat(rows, imgs, screen.substring(5));
        else if (screen.equals("aprsfreq")) buildAprsFreq(rows, imgs);
        else if (screen.equals("aprssym")) buildSymbols(rows, imgs);
        else if (screen.startsWith("wlbox:")) buildWlBox(rows, imgs, screen.substring(6));
        else if (screen.startsWith("wlmsg:")) buildWlMessage(rows, imgs, screen.substring(6));
        else if (screen.equals("wllog")) buildWlLog(rows, imgs);
        else if (screen.equals("wlaprs")) buildAprsMail(rows, imgs);
        else if (screen.startsWith("wlaprs:")) buildAprsMailSend(rows, imgs, screen.substring(7));
        else if (screen.equals("backup")) buildBackup(rows, imgs);
        else if (screen.equals("restore")) buildRestore(rows, imgs);
        else if (screen.equals("setup")) buildSetup(rows, imgs);
        else if (screen.startsWith("help:")) buildHelp(rows, imgs, screen.substring(5));
        else if (screen.equals("update")) buildUpdate(rows, imgs);
        else buildMain(rows, imgs);
        body.setTheme(theme, crt);
        body.setMinRows(0);
        body.setContent(rows, imgs);
        if (toTop) scroll.scrollTo(0, 0);
        renderInputBar();
        renderFooter();
    }

    /** Tool pages only need the clock ticking; rebuilding the whole log every second is wasted work. */
    private void refreshHeaderOnly() {
        if (screen.equals("log")) {
            boolean atBottom = isAtBottom();
            render(false);
            if (atBottom) scrollToBottom();
        } else {
            render(false);
        }
    }

    private boolean isAtBottom() {
        return scroll.getScrollY() + scroll.getHeight() >= body.getHeight() - body.lineHeight() * 3;
    }

    private void scrollToBottom() {
        scroll.post(() -> scroll.scrollTo(0, Math.max(0, body.getHeight() - scroll.getHeight())));
    }

    private void renderFooter() {
        List<TermView.Row> f = new ArrayList<>();
        if (!message.isEmpty() && System.currentTimeMillis() < messageUntil) {
            for (String line : wrap(message, COLS - 2)) f.add(center(line, messageTok, true));
        } else {
            message = "";
            f.add(new TermView.Row());
        }
        String hint;
        if (booting) hint = "TAP TO SKIP";
        else if (screen.equals("main")) hint = "TAP AN ITEM    BACK = EXIT";
        else if (screen.equals("term") || screen.startsWith("chat:")) hint = "TYPE BELOW    [ BACK = MENU ]";
        else hint = "TAP AN ITEM    [ BACK = MENU ]";
        TermView.Row h = center(hint, DIM, true);
        if (!booting && !screen.equals("main")) {
            h.tap = col -> onBackPressed();
            h.pressTok = DIM;
        } else {
            h.noPress();
        }
        f.add(h);
        footer.setTheme(theme, false);
        footer.setContent(f, null);
    }

    private void showMessage(String text, int tok) {
        message = text;
        messageTok = tok;
        messageUntil = System.currentTimeMillis() + 6000;
        renderFooter();
        handler.postDelayed(this::renderFooter, 6100);
    }

    // ================================================================ main menu

    /** 4-wide block letters in the Go Bag Command / APRS2TAK banner style. */
    private static final String[][] BANNER = {
            {"P", "███ ", "█  █", "███ ", "█   ", "█   "},
            {"O", " ██ ", "█  █", "█  █", "█  █", " ██ "},
            {"C", " ███", "█   ", "█   ", "█   ", " ███"},
            {"K", "█  █", "█ █ ", "██  ", "█ █ ", "█  █"},
            {"E", "████", "█   ", "███ ", "█   ", "████"},
            {"T", "████", " ██ ", " ██ ", " ██ ", " ██ "},
            {"A", " ██ ", "█  █", "████", "█  █", "█  █"},
    };

    private static String glyph(char c, int row) {
        for (String[] g : BANNER) if (g[0].charAt(0) == c) return g[row + 1];
        return "    ";
    }

    private void banner(List<TermView.Row> rows, String word) {
        int[] toks = {LOGO0, LOGO1, LOGO2, LOGO3, LOGO4};
        for (int i = 0; i < 5; i++) {
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < word.length(); k++) {
                if (k > 0) sb.append(' ');
                sb.append(glyph(word.charAt(k), i));
            }
            String line = sb.toString();
            int pad = Math.max(0, (COLS - line.length()) / 2);
            rows.add(new TermView.Row().add(spaces(pad), SEC0).add(line, toks[i]));
        }
    }

    private String call() {
        return prefs.getString(KEY_CALL, "");
    }

    private void buildMain(List<TermView.Row> rows, List<TermView.Img> imgs) {
        String call = call();
        PacketMonitor m = PacketMonitor.get();
        boolean run = m.isRunning();

        rows.add(new TermView.Row());
        imgs.add(new TermView.Img(Logos.badge(theme), 1, 1, 12, 6));
        rows.add(indent(14).add(" POCKETPACKET ", HOT, true, true));
        rows.add(indent(14).add(aprsMode() ? "APRS station" : "Packet radio terminal", SUB));
        rows.add(indent(14).add(utcClock(), HOT));
        rows.add(indent(14).add(localClock(), SUB));
        rows.add(modeLine(indent(14), call.isEmpty() ? "NO CALLSIGN" : call, 30));
        rows.add(new TermView.Row());
        rows.add(new TermView.Row());
        banner(rows, "POCKET");
        rows.add(new TermView.Row());
        banner(rows, "PACKET");
        rows.add(center("═══ by Hamer Radio Labs ═══", SUB, true));
        rows.add(new TermView.Row());
        String upd = updateVersion();
        if (!upd.isEmpty() && !upd.equals(prefs.getString(KEY_UPD_SKIP, ""))) {
            TermView.Row ur = center("► UPDATE v" + upd + " READY · TAP ◄", ALERT, true);
            ur.tap = c -> go("update");
            ur.pressTok = SEC0;
            rows.add(ur);
            rows.add(new TermView.Row());
        }
        // MODE: a slide switch, packet terminal (left) or APRS station (right)
        addModeSwitch(rows);
        rows.add(new TermView.Row());
        boolean aprsOn = aprsMode();
        mainButton(rows, aprsOn);

        // STATUS panel
        List<TermView.Row> st = new ArrayList<>();
        st.add(label("MONITOR").add(run ? "[RUNNING]" : "[OFF]", run ? HOT : DIM));
        if (run) {
            String in = m.input();
            boolean good = in.startsWith("DigiRig") || (btLink() && in.startsWith("Bluetooth TNC ("));
            st.add(label("INPUT").add(fit(in, W - 10), good ? SEC0 : ALERT, !good));
        } else if (btLink()) {
            String btn = prefs.getString(KEY_BTNAME, "");
            st.add(label("INPUT").add(btn.isEmpty() ? "Bluetooth TNC: none picked" : fit("Bluetooth TNC: " + btn, W - 10),
                    btn.isEmpty() ? DIM : SEC0, btn.isEmpty()));
        } else {
            boolean found = PacketMonitor.findUsbInput(this) != null;
            st.add(label("INPUT").add(found ? "DigiRig plugged in" : "no DigiRig", found ? SEC0 : DIM, !found));
        }
        if (btLink()) {
            st.add(label("AUDIO").add("n/a - the TNC does the modem", DIM));
        } else if (run && m.transmitting()) {
            st.add(label("AUDIO").add("TX  (sending, own audio)", HOT));
        } else if (run && m.silent()) {
            st.add(label("AUDIO").add("SILENT - another app has", ALERT));
            st.add(label("").add("the audio input", ALERT));
        } else if (run && level >= 0) {
            String word;
            int tok;
            if (clipping) { word = "TOO LOUD"; tok = ALERT; }
            else if (level < 5) { word = "QUIET"; tok = DIM; }
            else if (level < 20) { word = "LOW"; tok = SEC0; }
            else if (level <= 80) { word = "GOOD"; tok = HOT; }
            else { word = "HOT"; tok = ALERT; }
            st.add(label("AUDIO").add(bar(level), clipping ? ALERT : HOT)
                    .add(String.format(Locale.US, " %3d%% ", level), SEC0, false).add(word, tok));
        } else {
            st.add(label("AUDIO").add("n/a", DIM));
        }
        List<PacketMonitor.Entry> hist = m.history();
        int mine = 0;
        PacketMonitor.Entry last = null;
        for (PacketMonitor.Entry e : hist) {
            if (isMine(e)) mine++;
            if (e.frame != null) last = e;
        }
        st.add(label("HEARD").add(m.frameCount() + " frames", SEC0, false)
                .add(call.isEmpty() ? "" : "  ·  " + mine + " mine", SEC0, false));
        if (last != null) {
            st.add(label("LAST").add(fit(last.frame.source, 12), STN)
                    .add("  ·  " + last.time, SEC0, false));
        } else {
            st.add(label("LAST").add("nothing yet", DIM));
        }
        Ax25Link lk = m.link();
        if (lk.isConnected()) {
            st.add(label("LINK").add(fit(lk.remote(), 12), HOT).add("  ·  " + mins(m.connectedSince()), SEC0, false));
        } else if (!lk.isIdle()) {
            st.add(label("LINK").add((lk.state() == Ax25Link.State.CONNECTING ? "calling " : "closing ") + lk.remote(), STN));
        } else {
            st.add(label("LINK").add("not connected", DIM));
        }
        if (aprsOn) aprsStatus(st);
        winlinkStatus(st);
        panel(rows, "STATUS", SEC0, st);

        // Order: [A] APRS (APRS mode only), then MONITOR, TERMINAL, WINLINK, CONFIG, RADIO, HELP.
        // Section colors follow that order so neighbours never share a color.
        if (aprsOn) aprsSection(rows);
        int base = aprsOn ? 1 : 0;
        int s0 = HrlTheme.sec(base), sT = HrlTheme.sec(base + 1), sW = HrlTheme.sec(base + 2),
                s1 = HrlTheme.sec(base + 3), sR = HrlTheme.sec(base + 4), s2 = HrlTheme.sec(base + 5);

        // [M] MONITOR
        List<TermView.Row> mo = new ArrayList<>();
        mo.add(item(s0, 1, "Monitor", SEC0, run ? "[RUNNING]" : "[OFF]", run ? HOT : DIM, c -> toggleMonitor()));
        mo.add(item(s0, 2, "Packet log", SEC0, "[" + hist.size() + "]", HOT, c -> go("log")));
        mo.add(item(s0, 3, "Clear log", SEC0, null, HOT, c -> clearLog()));
        int nh = heardList(heardWindow()).size();
        mo.add(item(s0, 4, "Stations heard", SEC0, "[" + nh + "]", HOT, c -> go("heard")));
        section(rows, s0, 'M', "MONITOR", mo);

        // [T] TERMINAL
        List<TermView.Row> tm = new ArrayList<>();
        String ttag = lk.isConnected() ? "[CONNECTED]" : lk.isIdle() ? null : "[CALLING]";
        tm.add(item(sT, 1, "Terminal", SEC0, ttag, lk.isConnected() ? HOT : STN, c -> go("term")));
        tm.add(item(sT, 2, "Saved stations", SEC0, "[" + stations().size() + "]", HOT, c -> go("stations")));
        tm.add(item(sT, 3, "Saved routes", SEC0, "[" + routes().size() + "]", HOT, c -> go("routes")));
        tm.add(item(sT, 4, "Session logs", SEC0, "[" + m.sessionFiles().size() + "]", HOT, c -> go("logs")));
        section(rows, sT, 'T', "TERMINAL", tm);

        // [W] WINLINK
        winlinkSection(rows, sW);

        // [R] RADIO (built here, shown after CONFIG)
        List<TermView.Row> rd = new ArrayList<>();
        boolean rts = rtsPtt();
        final boolean bt = btLink();
        TermView.Tap digiOnly = c -> showMessage("That's a DigiRig setting. The Bluetooth TNC does this itself", DIM);
        if (bt) rd.add(item(sR, 1, "PTT", SEC0, "TNC", DIM, digiOnly));
        else rd.add(item(sR, 1, "PTT", SEC0, rts ? usbPttLabel() : "radio VOX", SUB, c -> togglePtt()));
        final String dTag = "◄ " + prefs.getInt(KEY_TXDELAY, 300) + "ms ►";
        rd.add(item(sR, 2, "TX delay", SEC0, dTag, HOT, c -> stepTap(c, dTag, "delay")));
        final String tTag = "◄ " + prefs.getInt(KEY_TXTAIL, 40) + "ms ►";
        rd.add(item(sR, 3, "TX tail", SEC0, tTag, HOT, c -> stepTap(c, tTag, "tail")));
        final String lTag = "◄ " + prefs.getInt(KEY_TXLEVEL, 50) + "% ►";
        if (bt) {
            rd.add(item(sR, 4, "TX audio level", SEC0, "TNC", DIM, digiOnly));
            rd.add(item(sR, 5, "RX audio source", SEC0, "TNC", DIM, digiOnly));
        } else {
            rd.add(item(sR, 4, "TX audio level", SEC0, lTag, HOT, c -> stepTap(c, lTag, "level")));
            rd.add(item(sR, 5, "RX audio source", SEC0, rxSource(), SUB, c -> cycleRxSource()));
        }
        rd.add(item(sR, 6, "Send test packet", SEC0, null, HOT, c -> sendTest()));
        boolean recNow = m.recording();
        if (bt) rd.add(item(sR, 7, "Record 30 s of audio", SEC0, "TNC", DIM, digiOnly));
        else rd.add(item(sR, 7, "Record 30 s of audio", SEC0, recNow ? "[REC]" : null, ALERT, c -> recordAudio()));
        rd.add(item(sR, 8, "Radio link", SEC0, bt ? "Bluetooth TNC" : "DigiRig", SUB, c -> toggleLink()));
        String btn = prefs.getString(KEY_BTNAME, "");
        rd.add(item(sR, 9, "Bluetooth TNC", SEC0, btn.isEmpty() ? "pick one" : fit(btn, 16), btn.isEmpty() ? DIM : SUB,
                c -> go("btpick")));
        boolean keep = prefs.getBoolean(KEY_BT_KEEP, false);
        rd.add(item(sR, 0, "Keep BT when closed", SEC0, keep ? "[ON]" : "[OFF]", keep ? HOT : DIM, c -> {
            prefs.edit().putBoolean(KEY_BT_KEEP, !keep).apply();
            showMessage(!keep ? "Swiping PocketPacket away leaves the Bluetooth radio connected"
                    : "Swiping PocketPacket away disconnects the Bluetooth radio", HOT);
            render(false);
        }));
        List<TermView.Row> radioRows = new ArrayList<>();
        section(radioRows, sR, 'R', "RADIO", rd, true, recNow ? "[REC]" : "");

        // [C] CONFIG
        boolean mineOnly = prefs.getBoolean(KEY_MINE, false);
        boolean batOk = batteryOk();
        List<TermView.Row> cf = new ArrayList<>();
        cf.add(item(s1, 1, "My callsign", SEC0, call.isEmpty() ? "none" : call, call.isEmpty() ? DIM : SUB,
                c -> editCallsign()));
        cf.add(item(s1, 2, "Log: only my call", SEC0, mineOnly ? "[ON]" : "[OFF]", mineOnly ? HOT : DIM,
                c -> toggleMine()));
        cf.add(item(s1, 3, "Color theme", SEC0, theme.name, SUB, c -> go("themes")));
        cf.add(item(s1, 4, "CRT scan lines", SEC0, crt ? "[ON]" : "[OFF]", crt ? HOT : DIM, c -> toggleCrt()));
        cf.add(item(s1, 5, "Battery", SEC0, batOk ? "[OK]" : "[FIX]", batOk ? HOT : ALERT, c -> fixBattery()));
        String tc = termCall();
        cf.add(item(s1, 6, "Terminal call", SEC0, tc.isEmpty() ? "none" : tc, tc.isEmpty() ? DIM : SUB, c -> editTermCall()));
        cf.add(item(s1, 7, "Setup guide", SEC0, null, HOT, c -> go("setup")));
        String uv = updateVersion();
        cf.add(item(s1, 8, "Updates", SEC0, updChecking ? "[CHECKING]" : uv.isEmpty() ? "[CHECK]" : "[v" + uv + " NEW]",
                uv.isEmpty() ? DIM : ALERT, c -> { if (updateVersion().isEmpty()) checkForUpdates(true); else go("update"); }));
        boolean ua = prefs.getBoolean(KEY_UPD_AUTO, true);
        cf.add(item(s1, 9, "Auto update check", SEC0, ua ? "[DAILY]" : "[OFF]", ua ? HOT : DIM, c -> {
            prefs.edit().putBoolean(KEY_UPD_AUTO, !prefs.getBoolean(KEY_UPD_AUTO, true)).apply();
            render(false);
        }));
        boolean ac = autocorrect();
        cf.add(item(s1, 0, "Autocorrect (terminal)", SEC0, ac ? "[ON]" : "[OFF]", ac ? HOT : DIM, c -> toggleAutocorrect()));

        cf.add(item(s1, "+", "Move to a new phone", SEC0, null, HOT, c -> go("backup")));
        section(rows, s1, 'C', "CONFIG", cf, !call.isEmpty(), batOk ? "" : "battery [FIX]");

        rows.addAll(radioRows);

        // [H] HELP
        List<TermView.Row> hl = new ArrayList<>();
        for (int i = 0; i < HelpText.IDS.length; i++) {
            final String id = HelpText.IDS[i];
            hl.add(item(s2, (i + 1) % 10, HelpText.MENU[i], SEC0, null, HOT,
                    c -> go(id.equals("check") ? "check" : "help:" + id)));
        }
        section(rows, s2, 'H', "HELP", hl, true, "");
        rows.add(new TermView.Row());
    }

    /**
     * The big button under the mode switch. Packet: the terminal, with the monitor started if it's off.
     * APRS: the messages (the terminal needs packet mode).
     */
    private void mainButton(List<TermView.Row> rows, boolean aprsOn) {
        PacketMonitor m = PacketMonitor.get();
        Ax25Link lk = m.link();
        String text, sub;
        Runnable action;
        if (!aprsOn) {
            text = "OPEN TERMINAL";
            sub = lk.isConnected() ? "connected to " + lk.remote() : !lk.isIdle() ? "calling " + lk.remote()
                    : m.isRunning() ? "monitor is running" : "starts the monitor too";
            action = () -> {
                go("term");
                if (!PacketMonitor.get().isRunning()) startWithPermission();
            };
        } else {
            int unread = m.aprs.messenger.unread();
            text = "APRS MESSAGES";
            sub = unread > 0 ? unread + " new" : "for the terminal, switch to PACKET";
            action = () -> go("aprsmsg");
        }
        final int w = COLS - 4;
        int tok = aprsOn ? LOGO1 : STN;                 // same colours as the mode switch
        TermView.Row[] box = {
                new TermView.Row().add("  ╔" + rep('═', w - 2) + "╗", tok),
                new TermView.Row().add("  ║", tok).add(middle("► " + text + " ◄", w - 2), HOT).add("║", tok),
                new TermView.Row().add("  ║", tok).add(middle(fit(sub, w - 4), w - 2), SUB, false).add("║", tok),
                new TermView.Row().add("  ╚" + rep('═', w - 2) + "╝", tok)};
        for (TermView.Row r : box) {
            r.tap = c -> action.run();
            r.pressFrom = 2;
            r.pressTo = 2 + w;
            r.pressTok = tok;
            rows.add(r);
        }
        rows.add(new TermView.Row());
    }

    private static String middle(String s, int width) {
        int left = Math.max(0, (width - s.length()) / 2);
        return pad(spaces(left) + s, width);
    }

    // ================================================================ tool pages

    private void pageHeader(List<TermView.Row> rows, List<TermView.Img> imgs, String title, String desc) {
        String call = call();
        rows.add(new TermView.Row());
        imgs.add(new TermView.Img(Logos.badge(theme), 1, 1, 8, 4));
        rows.add(indent(10).add(" " + title + " ", HOT, true, true));
        rows.add(indent(10).add(fit(desc, COLS - 10), SUB));
        rows.add(indent(10).add(utcClock(), HOT));
        rows.add(modeLine(indent(10), call.isEmpty() ? "POCKETPACKET" : call, COLS - 10));
        rows.add(new TermView.Row());
    }

    /** "KO6GVH  ·  [ PACKET MODE ]  v1.0" — the mode always shows, the version only if it fits. */
    private TermView.Row modeLine(TermView.Row r, String call, int width) {
        boolean aprs = aprsMode();
        String badge = aprs ? " APRS MODE " : " PACKET MODE ";
        String ver = "  v" + versionName();
        String head = call + "  ·  ";
        if (head.length() + badge.length() + ver.length() > width) head = call + " · ";   // tighter, keeps the version
        if (head.length() + badge.length() > width) head = "";
        r.add(head, SUB).add(badge, aprs ? LOGO1 : STN, true, true);
        if (head.length() + badge.length() + ver.length() <= width) r.add(ver, DIM);
        return r;
    }

    /** Wraps content rows (each at most W wide) in the double-line HRL frame. */
    private void frame(List<TermView.Row> rows, List<TermView.Row> content) {
        rows.add(new TermView.Row().add("╔═╡", FRAME).add(" HRL ", HOT, true, true).add("╞", FRAME)
                .add("▰", LOGO3).add("▰", LOGO2).add("▰", LOGO1).add(rep('═', COLS - 13) + "╗", FRAME));
        for (TermView.Row c : content) {
            TermView.Row r = new TermView.Row().add("║ ", FRAME);
            r.spans.addAll(c.spans);
            r.add(spaces(Math.max(0, COLS - 3 - c.length())), FRAME).add("║", FRAME);
            r.tap = c.tap;
            r.pressTok = c.pressTok;
            if (c.pressTo == 0) r.noPress();
            else {
                r.pressFrom = 1;
                r.pressTo = COLS - 1;
            }
            rows.add(r);
        }
        rows.add(new TermView.Row().add("╚" + rep('═', COLS - 2) + "╝", FRAME));
        rows.add(new TermView.Row());
    }

    private TermView.Row button(String label, int tok, Runnable action) {
        TermView.Row r = new TermView.Row().add(" ► ", HOT).add("[ " + fit(label, W - 8) + " ]", tok);
        r.tap = c -> action.run();
        r.pressTok = SEC0;
        return r;
    }

    // ---------------------------------------------------------------- packet log

    private boolean isMine(PacketMonitor.Entry e) {
        String c = call();
        return e.frame != null && !c.isEmpty() && e.frame.involves(c);
    }

    private boolean showInLog(PacketMonitor.Entry e) {
        return !prefs.getBoolean(KEY_MINE, false) || isMine(e);
    }

    private void buildLog(List<TermView.Row> rows, List<TermView.Img> imgs) {
        boolean mineOnly = prefs.getBoolean(KEY_MINE, false);
        String call = call();
        pageHeader(rows, imgs, "PACKET LOG", mineOnly && !call.isEmpty()
                ? "Only traffic to or from " + call : "Everything heard on frequency");
        boolean run = PacketMonitor.get().isRunning();

        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        c.add(button(run ? "Stop monitor" : "Start monitor", HOT, this::toggleMonitor));
        c.add(button("Only my call: " + (mineOnly ? "ON" : "OFF"), mineOnly ? HOT : SEC0, this::toggleMine));
        c.add(new TermView.Row().noPress());

        List<PacketMonitor.Entry> shown = new ArrayList<>();
        for (PacketMonitor.Entry e : PacketMonitor.get().history()) if (showInLog(e)) shown.add(e);
        if (shown.size() > LOG_ENTRIES) {
            c.add(new TermView.Row().add(fit("... " + (shown.size() - LOG_ENTRIES) + " older frames not shown", W), DIM).noPress());
            shown = shown.subList(shown.size() - LOG_ENTRIES, shown.size());
        }
        if (shown.isEmpty()) {
            c.add(new TermView.Row().add(run ? "Listening. Nothing heard yet." : "Nothing heard yet.", DIM).noPress());
            if (!run) c.add(new TermView.Row().add("Start the monitor to listen.", DIM).noPress());
        }
        for (PacketMonitor.Entry e : shown) addLogEntry(c, e);
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void addLogEntry(List<TermView.Row> out, PacketMonitor.Entry e) {
        if (e.frame == null) {
            List<String> lines = wrap("(not AX.25) " + e.raw.trim(), W - 9);
            for (int i = 0; i < lines.size(); i++) {
                out.add(new TermView.Row().add(i == 0 ? e.time + " " : spaces(9), DIM)
                        .add(lines.get(i), ALERT, false).noPress());
            }
            return;
        }
        Ax25Frame f = e.frame;
        boolean mine = isMine(e);
        List<String> head = wrap((e.tx ? "TX " : "") + f.header(), W - 9);
        for (int i = 0; i < head.size(); i++) {
            out.add(new TermView.Row().add(i == 0 ? e.time + " " : spaces(9), DIM)
                    .add(head.get(i), e.tx ? SUB : mine ? HOT : STN, true).noPress());
        }
        String text = f.infoText();
        for (String para : text.split("\n")) {
            if (para.trim().isEmpty()) continue;
            for (String w : wrap(para, W - 2)) {
                out.add(new TermView.Row().add("  " + w, SEC0, false).noPress());
            }
        }
        // APRS in plain English under the raw text
        String plain = PacketMonitor.get().aprsPlain(f);
        if (plain != null) {
            List<String> pl = wrap(plain, W - 4);
            for (int i = 0; i < pl.size(); i++) {
                out.add(new TermView.Row().add(i == 0 ? "  » " : "    ", HOT).add(pl.get(i), HOT, false).noPress());
            }
        }
    }

    private void clearLog() {
        PacketMonitor.get().clearHistory();
        render(false);
        showMessage("Log cleared", HOT);
    }

    // ---------------------------------------------------------------- terminal

    /** Commands the terminal handles itself; any other /command goes to the station. */
    private static final String[] OUR_CMDS = {"/c", "/connect", "/d", "/disc", "/disconnect", "/b", "/bye",
            "/s", "/stations", "/m", "/mon", "/monitor", "/j", "/heard", "/call", "/clear", "/cls", "/ac", "/h", "/help", "/?",
            "/r", "/route", "/routes", "/stop", "/msg", "/logs"};

    private static final String[] TERM_HELP = {
            "Packet Terminal - PocketPacket talks to",
            "other stations itself, through the DigiRig.",
            "  c CALL           connect (c MYNODE)",
            "  c CALL via X,Y   through digis or nodes",
            "  /d               disconnect",
            "  /s               saved stations",
            "  /r NAME          run a saved route",
            "  /stop            stop a route or message",
            "  /msg             write a BBS message",
            "  /logs            saved session logs",
            "  /m               channel monitor on/off",
            "  /j  [15m|1h|6h|all]  stations heard",
            "  /call CALL-SSID  this terminal's call",
            "  /clear           clear the screen",
            "  /ac              keyboard autocorrect on/off",
            "Any other /command (like /ex) goes to the",
            "station you're connected to. // sends a",
            "line starting with /. ▲ ▼ bring back",
            "earlier lines.",
    };

    String termCall() {
        return RadioSetup.termCall(prefs);
    }

    private boolean rtsPtt() {
        return !"vox".equals(prefs.getString(KEY_PTT, "rts"));
    }

    private void applyRadioSettings() {
        RadioSetup.applyRadio(this);
    }

    private boolean btLink() {
        return "bt".equals(prefs.getString(KEY_LINK, "digirig"));
    }

    /** Switch between the DigiRig and a Bluetooth TNC (restarts the monitor if it's running and idle). */
    private void toggleLink() {
        boolean bt = !btLink();
        PacketMonitor m = PacketMonitor.get();
        if (m.isRunning() && !m.link().isIdle()) {
            showMessage("Disconnect first, then change the radio link", ALERT);
            return;
        }
        prefs.edit().putString(KEY_LINK, bt ? "bt" : "digirig").apply();
        applyRadioSettings();
        if (bt && prefs.getString(KEY_BTADDR, "").isEmpty()) {
            go("btpick");
            showMessage("Radio link: Bluetooth TNC. Pick your TNC", HOT);
            return;
        }
        restartIfRunning(bt ? "Radio link: Bluetooth TNC" : "Radio link: DigiRig");
        render(false);
    }

    private void restartIfRunning(String what) {
        if (PacketMonitor.get().isRunning()) {
            MonitorService.stop(this);
            handler.postDelayed(this::startWithPermission, 900);
            showMessage(what + ". Restarting the monitor", HOT);
        } else {
            showMessage(what, HOT);
        }
    }

    private String rxSource() {
        return prefs.getString(KEY_RXSRC, "raw");
    }

    private void cycleRxSource() {
        String[] all = PacketMonitor.RX_SOURCES;
        int i = 0;
        for (int k = 0; k < all.length; k++) if (all[k].equals(rxSource())) i = k;
        String next = all[(i + 1) % all.length];
        prefs.edit().putString(KEY_RXSRC, next).apply();
        applyRadioSettings();
        String what = next.equals("raw") ? "raw (no Android processing)"
                : next.equals("voice") ? "voice recognition input" : "plain mic input (may have AGC)";
        if (PacketMonitor.get().isRunning()) {
            if (!PacketMonitor.get().link().isIdle()) {
                showMessage("RX audio: " + what + ". Applies next time the monitor starts", HOT);
            } else {
                MonitorService.stop(this);
                handler.postDelayed(this::beginMonitor, 900);
                showMessage("RX audio: " + what + ". Restarting the monitor", HOT);
            }
        } else {
            showMessage("RX audio: " + what, HOT);
        }
        render(false);
    }

    private void sendTest() {
        applyRadioSettings();
        String err = PacketMonitor.get().sendTest(termCall());
        if (err != null) {
            showMessage(err, ALERT);
            if (err.contains("USB access")) UsbPtt.requestPermission(this);
        } else {
            showMessage(btLink() ? "Test packet sent through the TNC as " + termCall()
                    : "Test packet sent as " + termCall() + ". Check your node's Direwolf log for its audio level", HOT);
        }
    }

    private void recordAudio() {
        String err = PacketMonitor.get().startRecording();
        showMessage(err != null ? err : "Recording 30 s of what the decoder hears...", err != null ? ALERT : HOT);
        render(false);
    }

    private List<TermSession.Target> stations() {
        return TermSession.parseStations(prefs.getString(KEY_STATIONS, DEFAULT_STATIONS));
    }

    private static String mins(long since) {
        long s = Math.max(0, (android.os.SystemClock.elapsedRealtime() - since) / 1000);
        if (s < 60) return s + "s";
        if (s < 3600) return (s / 60) + "m";
        return (s / 3600) + "h " + ((s % 3600) / 60) + "m";
    }

    private void buildInputBar() {
        inputBar = new LinearLayout(this);
        inputBar.setOrientation(LinearLayout.VERTICAL);
        inputBar.setBackgroundColor(Color.BLACK);
        inputBar.setVisibility(View.GONE);

        quickKeys = new TermView(this, regular, bold);
        inputBar.addView(quickKeys, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        inputRow.setPadding(dp(10), dp(2), dp(6), dp(2));
        promptView = new TextView(this);
        promptView.setTypeface(bold);
        promptView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        input = new EditText(this);
        input.setTypeface(bold);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(dp(4), dp(10), dp(4), dp(10));
        input.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        applyInputType(false);
        input.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_SEND || id == EditorInfo.IME_ACTION_DONE
                    || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN)) {
                enterLine();
                return true;
            }
            return false;
        });
        inputRow.addView(promptView);
        inputRow.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(6), dp(2), dp(6), dp(4));
        inputBar.addView(inputRow, lp);
    }

    /** Quick keys change with the situation; tap by column. */
    private static final String[] QUICK_IDLE = {"CONN", "ROUTES", "STATIONS", "▲", "MON", "HEARD"};
    private static final String[] QUICK_CONNECTED = {"BYE", "?", "/EX", "▲", "▼", "MSG", "ABC", "DISC"};
    private static final String[] QUICK_SCRIPT = {"STOP", "▲", "▼", "MON", "DISC"};

    private void renderInputBar() {
        boolean chat = screen.startsWith("chat:") && !booting;
        boolean on = (screen.equals("term") || chat) && !booting;
        inputBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) {
            hideKeyboard();
            input.setFilters(new InputFilter[0]);
            return;
        }
        if (chat) {
            renderChatBar(screen.substring(5));
            return;
        }
        input.setFilters(new InputFilter[0]);
        PacketMonitor m = PacketMonitor.get();
        Ax25Link lk = m.link();
        final String[] QUICK = m.scriptRunning() ? QUICK_SCRIPT : lk.isConnected() ? QUICK_CONNECTED : QUICK_IDLE;
        TermView.Row r = new TermView.Row();
        int total = 0;
        for (String q : QUICK) total += q.length() + 3;
        total -= 1;                                   // no space after the last key
        int pad = Math.max(0, (COLS - total) / 2);
        r.add(spaces(pad), SEC0);
        final int[] starts = new int[QUICK.length + 1];
        int col = pad;
        for (int i = 0; i < QUICK.length; i++) {
            starts[i] = col;
            boolean lit = (QUICK[i].equals("MON") && m.termMonitor())
                    || (QUICK[i].equals("ABC") && autocorrect())
                    || QUICK[i].equals("STOP") || (QUICK[i].equals("DISC") && !lk.isIdle());
            r.add("[", DIM).add(QUICK[i], lit ? HOT : SEC0, true).add(i == QUICK.length - 1 ? "]" : "] ", DIM);
            col += QUICK[i].length() + 3;
        }
        starts[QUICK.length] = col;
        r.tap = c -> {
            for (int i = 0; i < QUICK.length; i++) {
                if (c >= starts[i] - 1 && c < starts[i + 1]) {
                    quickKey(QUICK[i]);
                    return;
                }
            }
        };
        r.noPress();
        List<TermView.Row> rows = new ArrayList<>();
        rows.add(r);
        quickKeys.setTheme(theme, false);
        quickKeys.setContent(rows, null);

        String prompt = lk.isConnected() ? fit(m.currentNode(), 10) + "> " : "> ";
        promptView.setText(prompt);
        promptView.setTextColor(theme.color(HOT));
        input.setTextColor(theme.color(STN));
        input.setHintTextColor(theme.color(DIM));
        input.setHint(lk.isConnected() ? "type, then Enter" : "c MYNODE   or  /help");
        applyInputType(passwordPrompt());
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.BLACK);
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(2), theme.color(FRAME));
        inputRow.setBackground(bg);
    }

    private static final String[] QUICK_CHAT = {"MESSAGES", "STATIONS", "BEACON"};

    private void renderChatBar(String other) {
        TermView.Row r = new TermView.Row();
        int total = 0;
        for (String q : QUICK_CHAT) total += q.length() + 3;
        int pad = Math.max(0, (COLS - total + 1) / 2);
        r.add(spaces(pad), SEC0);
        final int[] starts = new int[QUICK_CHAT.length + 1];
        int col = pad;
        for (int i = 0; i < QUICK_CHAT.length; i++) {
            starts[i] = col;
            r.add("[", DIM).add(QUICK_CHAT[i], SEC0, true).add("] ", DIM);
            col += QUICK_CHAT[i].length() + 3;
        }
        starts[QUICK_CHAT.length] = col;
        r.tap = c -> {
            for (int i = 0; i < QUICK_CHAT.length; i++) {
                if (c >= starts[i] - 1 && c < starts[i + 1]) {
                    String k = QUICK_CHAT[i];
                    if (k.equals("MESSAGES")) {
                        if (!stack.isEmpty() && stack.peek().equals("aprsmsg")) onBackPressed();
                        else go("aprsmsg");
                    } else if (k.equals("STATIONS")) go("aprs");
                    else beaconNow();
                    return;
                }
            }
        };
        r.noPress();
        List<TermView.Row> rows = new ArrayList<>();
        rows.add(r);
        quickKeys.setTheme(theme, false);
        quickKeys.setContent(rows, null);
        promptView.setText(fit(other, 10) + "> ");
        promptView.setTextColor(theme.color(HOT));
        input.setTextColor(theme.color(STN));
        input.setHintTextColor(theme.color(DIM));
        input.setHint("message, then Enter");
        // normal typing (with suggestions) for chat text; long text is split into 67-character messages
        int type = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
        if (input.getInputType() != type) {
            input.setInputType(type);
            input.setTypeface(bold);
        }
        input.setHorizontallyScrolling(false);
        input.setMaxLines(4);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(200)});
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.BLACK);
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(2), theme.color(FRAME));
        inputRow.setBackground(bg);
    }

    private boolean autocorrect() {
        return prefs.getBoolean(KEY_AUTOCORRECT, false);
    }

    /** CONFIG 0, the ABC quick key and /ac: the keyboard's autocorrect and suggestions in the terminal. */
    private void toggleAutocorrect() {
        boolean on = !autocorrect();
        prefs.edit().putBoolean(KEY_AUTOCORRECT, on).apply();
        if (screen.equals("term") && input != null) applyInputType(passwordPrompt());
        render(false);
        showMessage(on ? "Autocorrect ON: good for chatting. Watch call signs and commands (ABC turns it off)"
                : "Autocorrect OFF: call signs and commands stay as typed", HOT);
    }

    /**
     * Autocorrect off (the default): no suggestions, because they "fix" call signs and node commands.
     * The visible-password variation is the one every keyboard honours.
     * Autocorrect on (CONFIG 0, ABC, /ac): normal typing with suggestions and capitalised sentences,
     * for chatting. Passwords never get suggestions. The box wraps up to 4 lines as you type, and
     * Enter still sends because the input type stays single-line.
     */
    private void applyInputType(boolean secret) {
        int type;
        if (!secret && autocorrect()) {
            type = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
        } else {
            type = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        }
        if (input.getInputType() != type) {
            int sel = input.getSelectionEnd();
            input.setInputType(type);
            input.setTypeface(bold);
            if (sel >= 0 && sel <= input.getText().length()) input.setSelection(sel);
        }
        input.setHorizontallyScrolling(false);
        input.setMaxLines(4);
    }

    // ---------- command history (like ↑↓ in the desktop terminal)
    private static final String KEY_HIST = "termHist";
    private int histPos = -1;

    private List<String> history() {
        String h = prefs.getString(KEY_HIST, "");
        List<String> out = new ArrayList<>();
        if (!h.isEmpty()) for (String l : h.split("\u0001")) out.add(l);
        return out;
    }

    private void remember(String line) {
        if (line.trim().isEmpty()) return;
        List<String> h = history();
        if (!h.isEmpty() && h.get(h.size() - 1).equals(line)) return;
        h.add(line);
        while (h.size() > 100) h.remove(0);
        prefs.edit().putString(KEY_HIST, String.join("\u0001", h)).apply();
    }

    private void histStep(int dir) {
        List<String> h = history();
        if (h.isEmpty()) {
            showMessage("No earlier lines yet", DIM);
            return;
        }
        if (dir < 0) histPos = histPos < 0 ? h.size() - 1 : Math.max(0, histPos - 1);
        else if (histPos >= 0) histPos = histPos + 1 >= h.size() ? -1 : histPos + 1;
        input.setText(histPos < 0 ? "" : h.get(histPos));
        input.setSelection(input.getText().length());
        showKeyboard();
    }

    /** Send a line on the connection now, as if typed (quick keys BYE, ?, /EX). */
    private void sendNow(String line) {
        if (!PacketMonitor.get().link().isConnected()) {
            showMessage("Not connected", ALERT);
            return;
        }
        PacketMonitor.get().sendLine(line);
        session().add(line, TermSession.Kind.TX);
        render(false);
        scrollToBottom();
    }

    private void quickKey(String k) {
        switch (k) {
            case "BYE": sendNow("B"); break;
            case "?": sendNow("?"); break;
            case "/EX": sendNow("/EX"); break;
            case "▲": histStep(-1); break;
            case "▼": histStep(1); break;
            case "MSG": composeMessage(); break;
            case "ABC": toggleAutocorrect(); break;
            case "STOP": command("/stop"); break;
            case "ROUTES": go("routes"); break;
            case "CONN":
                if (!PacketMonitor.get().link().isIdle()) {
                    showMessage("Already connected - DISC first", ALERT);
                } else {
                    input.setText("c ");
                    input.setSelection(input.getText().length());
                    showKeyboard();
                }
                break;
            case "DISC": command("/d"); break;
            case "STATIONS": go("stations"); break;
            case "MON": command("/m"); break;
            case "HELP": command("/help"); break;
            case "HEARD": command("/j"); break;
            default: break;
        }
    }

    private void showKeyboard() {
        input.requestFocus();
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null && input != null) im.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }

    /** Is the station asking for a password? Then the typed text is hidden, like the desktop terminal. */
    private boolean passwordPrompt() {
        return PacketMonitor.get().session().partial().toLowerCase(Locale.US)
                .matches(".*pass(word)?\\s*[:>]?\\s*$");
    }

    private TermSession session() {
        return PacketMonitor.get().session();
    }

    private void enterLine() {
        if (screen.startsWith("chat:")) {
            String t = input.getText().toString().replace('\n', ' ').replace('\r', ' ');
            input.setText("");
            sendAprsMessage(screen.substring(5), t);
            return;
        }
        String line = input.getText().toString().replace('\n', ' ').replace('\r', ' ');
        input.setText("");
        histPos = -1;
        boolean secretNow = passwordPrompt();
        if (!secretNow) remember(line);
        PacketMonitor m = PacketMonitor.get();
        Ax25Link lk = m.link();
        boolean connected = lk.isConnected();
        if (line.startsWith("//")) {
            line = line.substring(1);                         // "//text" always sends "/text"
        } else if (line.startsWith("/") && connected && !isOurCommand(line)) {
            // a slash command for the node or BBS (like /ex): send it
        } else if (line.startsWith("/")) {
            command(line.trim());
            scrollToBottom();
            return;
        }
        if (!connected) {
            if (line.trim().isEmpty()) return;
            if (!lk.isIdle()) {
                session().add("Still " + (lk.state() == Ax25Link.State.CONNECTING ? "connecting to " : "closing ")
                        + lk.remote() + " - wait, or /d to give up", TermSession.Kind.ERR);
            } else {
                TermSession.Target t = TermSession.connectRequest(line);
                if (t != null) doConnect(t);
                else session().add("Not connected - type c and a call sign (c MYNODE), or /s for your saved stations",
                        TermSession.Kind.ERR);
            }
            render(false);
            scrollToBottom();
            return;
        }
        boolean secret = passwordPrompt();
        m.sendLine(line);
        session().add(secret ? rep('*', line.length()) : line, TermSession.Kind.TX);
        render(false);
        scrollToBottom();
    }

    private static boolean isOurCommand(String line) {
        String k = line.trim().split("\\s+")[0].toLowerCase(Locale.US);
        for (String c : OUR_CMDS) if (c.equals(k)) return true;
        return false;
    }

    private void command(String c) {
        PacketMonitor m = PacketMonitor.get();
        String[] w = c.trim().split("\\s+", 2);
        String k = w[0].toLowerCase(Locale.US);
        String rest = w.length > 1 ? w[1].trim() : "";
        TermSession ses = session();
        switch (k) {
            case "/c":
            case "/connect":
                if (rest.isEmpty()) {
                    ses.add("Type c and a call sign, like  c MYNODE  or  c N0CALL-5 via MYNODE", TermSession.Kind.ERR);
                } else {
                    TermSession.Target t = TermSession.parseTarget(rest);
                    if (t == null) ses.add("That doesn't look like a call sign. Example:  c N0CALL-5  or  c N0CALL-5 via MYNODE",
                            TermSession.Kind.ERR);
                    else doConnect(t);
                }
                break;
            case "/d": case "/disc": case "/disconnect": case "/b": case "/bye":
                if (!m.disconnect()) ses.add("Not connected.", TermSession.Kind.ERR);
                break;
            case "/s": case "/stations":
                go("stations");
                return;
            case "/m": case "/mon": case "/monitor":
                boolean on = m.toggleTermMonitor();
                ses.add("Monitor " + (on ? "ON - everything heard on the channel shows here, dimmed" : "OFF"),
                        TermSession.Kind.SYS);
                break;
            case "/call": {
                String nc = rest.toUpperCase(Locale.US);
                if (!nc.matches(TermSession.CALL_RX)) {
                    ses.add("Type /call and a call sign, like /call N0CALL-7", TermSession.Kind.ERR);
                } else if (!m.link().isIdle()) {
                    ses.add("Disconnect first (/d), then change your call sign", TermSession.Kind.ERR);
                } else {
                    prefs.edit().putString(KEY_TERMCALL, nc).apply();
                    applyAprsSettings();
                    ses.add("Now using " + nc, TermSession.Kind.SYS);
                }
                break;
            }
            case "/r": case "/route": case "/routes":
                if (rest.isEmpty()) {
                    go("routes");
                    return;
                }
                runRoute(rest);
                break;
            case "/stop":
                if (m.scriptRunning()) m.stopScript();
                else ses.add("Nothing is running.", TermSession.Kind.ERR);
                break;
            case "/msg":
                composeMessage();
                return;
            case "/logs":
                go("logs");
                return;
            case "/j": case "/heard": {
                long win = heardWindow();
                if (!rest.isEmpty()) {
                    long w2 = HeardList.parseWindow(rest);
                    if (w2 < 0) {
                        ses.add("Use a time like  /j 15m  /j 6h  or  /j all", TermSession.Kind.ERR);
                        break;
                    }
                    win = w2;
                }
                printHeard(ses, win);
                break;
            }
            case "/ac":
                toggleAutocorrect();
                break;
            case "/clear": case "/cls":
                ses.clear();
                break;
            case "/h": case "/help": case "/?":
                for (String l : TERM_HELP) ses.add(l, TermSession.Kind.SYS);
                break;
            default:
                ses.add("Unknown command " + k + " - type /help", TermSession.Kind.ERR);
                break;
        }
        render(false);
        scrollToBottom();
    }

    // ---------------------------------------------------------------- stations heard (packet)

    private long heardWindow() {
        return prefs.getLong(KEY_HEARD_WIN, 3600_000L);
    }

    /** Our own calls, left out of the HEARD list. */
    private Set<String> ownCalls() {
        Set<String> own = new HashSet<>();
        String t = termCall(), a = aprsCall();
        if (!t.isEmpty()) own.add(t.toUpperCase(Locale.US));
        if (!a.isEmpty()) own.add(a.toUpperCase(Locale.US));
        return own;
    }

    private List<HeardList.Station> heardList(long win) {
        return PacketMonitor.get().heard.list(win, System.currentTimeMillis(), ownCalls());
    }

    /** One line of the HEARD list:  CALL  age  count×  what / via DIGI  (fits the terminal's 40 columns) */
    private static String heardLine(HeardList.Station s, long now) {
        String tail = s.what();
        if (!s.direct) tail = (tail.isEmpty() ? "" : tail + " ") + "via " + s.via;
        else if (tail.isEmpty()) tail = "direct";
        String n = s.count > 9999 ? "9999+" : s.count + "×";
        return pad(s.call, 10) + pad(HeardList.age(now - s.last), 5) + pad(n, 6) + fit(tail, W - 21);
    }

    /** /j and the HEARD key: the list printed into the terminal. */
    private void printHeard(TermSession ses, long win) {
        long now = System.currentTimeMillis();
        List<HeardList.Station> list = heardList(win);
        ses.add("HEARD (" + (win > 0 ? "last " + HeardList.windowLabel(win) : "last 24 h")
                + ", " + list.size() + " station" + (list.size() == 1 ? "" : "s") + ")", TermSession.Kind.SYS);
        if (!list.isEmpty()) ses.add(pad("CALL", 10) + pad("LAST", 5) + pad("HEARD", 6) + "WHAT / PATH", TermSession.Kind.SYS);
        if (list.isEmpty()) {
            ses.add(PacketMonitor.get().isRunning() ? "  Nothing heard yet in that time."
                    : "  Nothing heard yet. Start the monitor (MONITOR 1) or connect.", TermSession.Kind.SYS);
            return;
        }
        int shown = 0;
        for (HeardList.Station st : list) {
            ses.add(heardLine(st, now), TermSession.Kind.SYS);
            if (++shown >= 30) {
                ses.add("  ... and " + (list.size() - shown) + " more: MONITOR 4 shows them all", TermSession.Kind.SYS);
                break;
            }
        }
    }

    private void buildHeard(List<TermView.Row> rows, List<TermView.Img> imgs) {
        long win = heardWindow();
        long now = System.currentTimeMillis();
        List<HeardList.Station> list = heardList(win);
        pageHeader(rows, imgs, "STATIONS HEARD", "On the channel · tap one to connect");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        final String wTag = "◄ " + HeardList.windowLabel(win) + " ►";
        TermView.Row wr = new TermView.Row().add(" ► ", HOT).add("Time window  ", SEC0).add(wTag, HOT);
        wr.tap = col -> {
            int i = 0;
            for (int k = 0; k < HEARD_WINDOWS.length; k++) if (HEARD_WINDOWS[k] == win) i = k;
            boolean back = col < 2 + 3 + 13 + wTag.length() / 2;     // tap on the ◄ half steps back
            i = (i + (back ? HEARD_WINDOWS.length - 1 : 1)) % HEARD_WINDOWS.length;
            prefs.edit().putLong(KEY_HEARD_WIN, HEARD_WINDOWS[i]).apply();
            render(false);
        };
        wr.pressTok = SEC0;
        c.add(wr);
        c.add(new TermView.Row().noPress());
        if (list.isEmpty()) {
            c.add(new TermView.Row().add(PacketMonitor.get().isRunning()
                    ? "Listening. Nothing heard in this time window." : "Nothing heard yet. Start the monitor (MONITOR 1).",
                    DIM).noPress());
        }
        for (final HeardList.Station st : list) {
            String what = st.what();
            TermView.Row r1 = new TermView.Row().add(pad(st.call, 10), STN, true)
                    .add(pad(fit(what, 14), 15), SUB, false)
                    .add(pad(HeardList.age(now - st.last), 5), DIM)
                    .add(fit(st.count + "×", W - 30), SEC0, false);
            TermView.Row r2 = new TermView.Row().add("  " + fit(st.direct ? "heard direct" : "via " + st.via, W - 2),
                    st.direct ? HOT : DIM, false);
            TermView.Tap open = col -> go("heardst:" + st.call);
            r1.tap = open;
            r2.tap = open;
            r1.pressTok = SEC0;
            r2.pressTok = SEC0;
            c.add(r1);
            c.add(r2);
        }
        c.add(new TermView.Row().noPress());
        c.add(button("Clear the list", DIM, () -> {
            PacketMonitor.get().heard.clear();
            PacketMonitor.get().saveHeard(true);
            render(false);
            showMessage("HEARD list cleared", DIM);
        }));
        c.add(new TermView.Row().noPress());
        for (String l : wrap("Kept for 24 hours, even if the app is closed. In the terminal, HEARD or /j prints this list; "
                + "/j 6h shows a different time window once.", W)) {
            c.add(new TermView.Row().add(l, DIM, false).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void buildHeardStation(List<TermView.Row> rows, List<TermView.Img> imgs, String call) {
        long now = System.currentTimeMillis();
        HeardList.Station st = PacketMonitor.get().heard.find(call);
        pageHeader(rows, imgs, call, st == null ? "No longer in the list" : st.what().isEmpty() ? "Heard on the channel" : st.what());
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        if (st != null) {
            kv(c, "LAST", HeardList.age(now - st.last) + " ago", HOT);
            kv(c, "FIRST", HeardList.age(now - st.first) + " ago", SEC0);
            kv(c, "FRAMES", String.valueOf(st.count), SEC0);
            kv(c, "PATH", st.direct ? "heard direct" : "via " + st.via, st.direct ? HOT : SEC0);
            if (!st.alias.isEmpty()) kv(c, "ALIAS", st.alias, SEC0);
            c.add(new TermView.Row().noPress());
            final String target = st.call + (st.pathForConnect().isEmpty() ? "" : " via " + st.pathForConnect());
            c.add(button("Connect: c " + target, HOT, () -> {
                TermSession.Target t = TermSession.parseTarget(target);
                while (!stack.isEmpty() && !screen.equals("term")) screen = stack.pop();
                if (!screen.equals("term")) {
                    stack.clear();
                    stack.push("main");
                    screen = "term";
                }
                render(true);
                scrollToBottom();
                if (t == null) session().add("Can't connect to " + target, TermSession.Kind.ERR);
                else if (!PacketMonitor.get().link().isIdle()) session().add("Already connected - /d first", TermSession.Kind.ERR);
                else doConnect(t);
                render(false);
            }));
            c.add(button("Save to my stations", SEC0, () -> {
                String line = target + (st.what().isEmpty() ? "" : " # " + st.what());
                String cur = prefs.getString(KEY_STATIONS, DEFAULT_STATIONS);
                if (!cur.isEmpty() && !cur.endsWith("\n")) cur += "\n";
                prefs.edit().putString(KEY_STATIONS, cur + line + "\n").apply();
                showMessage("Saved " + st.call + " to your stations", HOT);
            }));
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    /** Opens the terminal and connects from there. */
    private void connectInTerminal(TermSession.Target t) {
        while (!stack.isEmpty() && !screen.equals("term")) screen = stack.pop();
        if (!screen.equals("term")) {
            stack.clear();
            stack.push("main");
            screen = "term";
        }
        render(true);
        scrollToBottom();
        if (!PacketMonitor.get().link().isIdle()) session().add("Already connected - /d first", TermSession.Kind.ERR);
        else doConnect(t);
        render(false);
    }

    private void doConnect(TermSession.Target t) {
        PacketMonitor m = PacketMonitor.get();
        applyRadioSettings();
        String err = m.connect(this, t, termCall());
        if (err == null) return;
        if (err.equals("START")) {
            startWithPermission();
            return;
        }
        session().add(err, TermSession.Kind.ERR);
        if (err.contains("USB access")) UsbPtt.requestPermission(this);
    }

    private void buildTerm(List<TermView.Row> rows, List<TermView.Img> imgs) {
        PacketMonitor m = PacketMonitor.get();
        Ax25Link lk = m.link();
        String tc = termCall();
        pageHeader(rows, imgs, "TERMINAL", (tc.isEmpty() ? "no call sign" : "as " + tc)
                + "  ·  PTT " + (rtsPtt() ? ("AIOC".equals(UsbPtt.kind(this)) ? "DTR" : "RTS") : "VOX"));

        List<TermView.Row> c = new ArrayList<>();
        // status line, like the desktop terminal
        TermView.Row st = new TermView.Row();
        String via = m.via().length > 0 ? " via " + String.join(",", m.via()) : "";
        switch (lk.state()) {
            case CONNECTED: {
                String at = m.currentNode();
                String where = at.equals(lk.remote()) ? "" : "  ·  at " + at;
                st.add(fit("● CONNECTED to " + lk.remote() + via + where + "  " + mins(m.connectedSince()), W - 6), HOT);
                if (m.scriptRunning()) {
                    c.add(st.noPress());
                    st = new TermView.Row().add(fit("  ▶ running: " + m.scriptName() + "   (STOP to cancel)", W), STN);
                }
                break;
            }
            case TIMER_RECOVERY:
                st.add(fit("● " + lk.remote() + "  checking the link " + lk.retryCount() + "/10", W - 6), STN);
                break;
            case CONNECTING:
                st.add(fit("◌ CONNECTING to " + lk.remote() + via + "  try " + lk.retryCount() + "/10", W - 6), STN);
                break;
            case DISCONNECTING:
                st.add(fit("◌ DISCONNECTING from " + lk.remote() + " ...", W - 6), STN);
                break;
            default:
                if (m.isRunning()) st.add("○ not connected  ·  c CALL  ·  /s", SUB, false);
                else st.add("○ radio off  ·  connecting turns it on", DIM);
                break;
        }
        if (m.transmitting()) {
            st.add(spaces(Math.max(1, W - 4 - st.length())), SEC0).add(" TX ", ALERT, true, true);
        }
        c.add(st.noPress());
        if (lk.isConnected() && lk.unacked() > 0) {
            int n = lk.unacked();
            c.add(new TermView.Row().add("  " + n + " frame" + (n == 1 ? "" : "s") + " waiting for an ack", DIM).noPress());
        }
        TermView.Row sep = new TermView.Row().add(rep('─', W - 11) + " ", FRAME, false)
                .add("[ CLEAR ]", SUB).add(" ─", FRAME, false);
        sep.tap = cl -> {
            PacketMonitor.get().session().clear();
            showMessage("Screen cleared (session logs keep everything)", DIM);
            render(false);
        };
        sep.pressTok = SEC0;
        c.add(sep);

        List<TermSession.Line> lines = m.session().view(W, 600);
        if (lines.isEmpty()) {
            for (String l : TERM_HELP) c.add(new TermView.Row().add(l, HOT).noPress());
        }
        for (TermSession.Line l : lines) {
            int tok;
            boolean b = true;
            switch (l.kind) {
                case TX: tok = STN; break;
                case SYS: tok = HOT; break;
                case ERR: tok = ALERT; break;
                case MON: tok = DIM; b = false; break;
                default: tok = SUB; b = false; break;
            }
            c.add(new TermView.Row().add(l.text, tok, b).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    // ---------------------------------------------------------------- Bluetooth TNC picker

    private final List<String[]> bleFound = new ArrayList<>();    // {address, name}
    private boolean bleScanning;
    private android.bluetooth.le.ScanCallback scanCb;

    private void requestBtPermission() {
        if (Build.VERSION.SDK_INT >= 31) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT);
        }
    }

    private void openBtSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        } catch (Exception e) {
            showMessage("Open Android Settings, Bluetooth", ALERT);
        }
    }

    private static String btType(android.bluetooth.BluetoothDevice d) {
        try {
            switch (d.getType()) {
                case android.bluetooth.BluetoothDevice.DEVICE_TYPE_CLASSIC: return "classic";
                case android.bluetooth.BluetoothDevice.DEVICE_TYPE_LE: return "BLE";
                case android.bluetooth.BluetoothDevice.DEVICE_TYPE_DUAL: return "dual";
                default: return "?";
            }
        } catch (SecurityException e) {
            return "?";
        }
    }

    private void pickTnc(String address, String name, boolean le) {
        prefs.edit().putString(KEY_BTADDR, address).putString(KEY_BTNAME, name).putBoolean(KEY_BTLE, le)
                .putString(KEY_LINK, "bt").apply();
        applyRadioSettings();
        onBackPressed();
        if (PacketMonitor.get().isRunning()) {
            restartIfRunning("Bluetooth TNC: " + name);
        } else {                                    // picking it connects to it
            showMessage("Connecting to " + name, HOT);
            startWithPermission();
        }
    }

    @SuppressWarnings("MissingPermission")
    private void buildBtPick(List<TermView.Row> rows, List<TermView.Img> imgs) {
        String cur = prefs.getString(KEY_BTNAME, "");
        pageHeader(rows, imgs, "BLUETOOTH TNC", cur.isEmpty() ? "Pick the TNC or radio to use" : "Using " + cur);
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        android.bluetooth.BluetoothAdapter a = BtTnc.adapter(this);
        if (a == null) {
            c.add(new TermView.Row().add("This phone has no Bluetooth.", ALERT).noPress());
            frame(rows, c);
            return;
        }
        if (!btPermitted()) {
            c.add(new TermView.Row().add("PocketPacket needs permission to use", SEC0, false).noPress());
            c.add(new TermView.Row().add("Bluetooth to list and reach your TNC.", SEC0, false).noPress());
            c.add(new TermView.Row().noPress());
            c.add(button("Allow Bluetooth", HOT, this::requestBtPermission));
            c.add(new TermView.Row().noPress());
            frame(rows, c);
            return;
        }
        if (!a.isEnabled()) {
            c.add(new TermView.Row().add("Bluetooth is off.", ALERT).noPress());
            c.add(button("Turn Bluetooth on", HOT, () -> action("bton")));
            c.add(new TermView.Row().noPress());
        }

        // paired devices
        String t = " PAIRED ";
        c.add(new TermView.Row().add(spaces((W - t.length()) / 2), SEC0).add(t, HOT, true, true).noPress());
        c.add(new TermView.Row().noPress());
        java.util.Set<android.bluetooth.BluetoothDevice> bonded = null;
        try {
            bonded = a.getBondedDevices();
        } catch (SecurityException ignored) {
        }
        String curAddr = prefs.getString(KEY_BTADDR, "");
        if (bonded == null || bonded.isEmpty()) {
            c.add(new TermView.Row().add("Nothing paired yet.", DIM).noPress());
        } else {
            for (final android.bluetooth.BluetoothDevice d : bonded) {
                String name;
                try {
                    name = d.getName();
                } catch (SecurityException e) {
                    name = null;
                }
                final String nm = name == null || name.isEmpty() ? d.getAddress() : name;
                boolean sel = d.getAddress().equals(curAddr);
                TermView.Row r = new TermView.Row().add(sel ? "[x] " : "[ ] ", sel ? HOT : SEC0)
                        .add(pad(fit(nm, W - 14), W - 14), sel ? HOT : SEC0, sel)
                        .add(String.format(Locale.US, "%10s", btType(d)), DIM);
                r.tap = col -> pickTnc(d.getAddress(), nm, "BLE".equals(btType(d)));
                r.pressTok = SEC0;
                c.add(r);
            }
        }
        c.add(new TermView.Row().noPress());
        c.add(button("Open Bluetooth settings (to pair)", SEC0, this::openBtSettings));
        c.add(new TermView.Row().noPress());

        // BLE scan
        t = " NEARBY BLE ";
        c.add(new TermView.Row().add(spaces((W - t.length()) / 2), SEC0).add(t, HOT, true, true).noPress());
        c.add(new TermView.Row().noPress());
        c.add(button(bleScanning ? "Scanning... (10 s)" : "Scan for BLE TNCs (10 s)", bleScanning ? DIM : HOT,
                this::startBleScan));
        synchronized (bleFound) {
            if (bleFound.isEmpty() && !bleScanning) {
                c.add(new TermView.Row().add("BLE TNCs (like the Mobilinkd TNC4) often", DIM).noPress());
                c.add(new TermView.Row().add("don't pair: scan for them here instead.", DIM).noPress());
            }
            for (final String[] f : bleFound) {
                boolean sel = f[0].equals(curAddr);
                TermView.Row r = new TermView.Row().add(sel ? "[x] " : "[ ] ", sel ? HOT : SEC0)
                        .add(pad(fit(f[1], W - 14), W - 14), sel ? HOT : SEC0, sel)
                        .add(String.format(Locale.US, "%10s", "BLE"), DIM);
                r.tap = col -> pickTnc(f[0], f[1], true);
                r.pressTok = SEC0;
                c.add(r);
            }
        }
        c.add(new TermView.Row().noPress());
        for (String l : wrap("Your TNC must be in KISS mode. Classic Bluetooth TNCs (Kenwood TH-D74/D75, "
                + "Mobilinkd TNC2/TNC3, many others) need pairing first in Android's Bluetooth settings. "
                + "BLE TNCs show up in the scan. See HELP 7.", W)) {
            c.add(new TermView.Row().add(l, DIM).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    @SuppressWarnings("MissingPermission")
    private void startBleScan() {
        if (bleScanning) return;
        if (!btScanPermitted()) {
            if (Build.VERSION.SDK_INT >= 31) {
                requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT}, REQ_BTSCAN);
            } else {
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_BTSCAN);
            }
            return;
        }
        android.bluetooth.BluetoothAdapter a = BtTnc.adapter(this);
        if (a == null || !a.isEnabled()) {
            showMessage("Turn Bluetooth on first", ALERT);
            return;
        }
        // A radio that's connected to another app doesn't show up in a scan, so get it free first.
        if (claiming) return;
        claiming = true;
        showMessage("Getting the radio ...", HOT);
        RadioHandoff.claim(this, prefs.getString(KEY_BTADDR, ""), prefs.getString(KEY_BTNAME, ""), () -> {
            claiming = false;
            if (!isFinishing() && !isDestroyed()) bleScanNow(a);
        }, why -> {
            claiming = false;
            showMessage(why == null ? "Scan cancelled" : why, why == null ? DIM : ALERT);
            render(false);
        });
    }

    @SuppressWarnings("MissingPermission")
    private void bleScanNow(android.bluetooth.BluetoothAdapter a) {
        final android.bluetooth.le.BluetoothLeScanner sc = a.getBluetoothLeScanner();
        if (sc == null) {
            showMessage("BLE scanning isn't available", ALERT);
            return;
        }
        synchronized (bleFound) {
            bleFound.clear();
        }
        scanCb = new android.bluetooth.le.ScanCallback() {
            @Override
            public void onScanResult(int type, android.bluetooth.le.ScanResult r) {
                android.bluetooth.BluetoothDevice d = r.getDevice();
                String name = null;
                if (r.getScanRecord() != null) name = r.getScanRecord().getDeviceName();
                if (name == null) {
                    try {
                        name = d.getName();
                    } catch (SecurityException ignored) {
                    }
                }
                if (name == null || name.isEmpty()) return;        // unnamed: almost never a TNC
                synchronized (bleFound) {
                    for (String[] f : bleFound) if (f[0].equals(d.getAddress())) return;
                    // the same name at a new address: the radio changed its address, so keep the new one
                    final String nm = name;
                    bleFound.removeIf(f -> f[1].equals(nm) && nm.startsWith("UV5R"));
                    bleFound.add(new String[]{d.getAddress(), name});
                }
                runOnUiThread(() -> {
                    if (screen.equals("btpick")) render(false);
                });
            }
        };
        try {
            sc.startScan(scanCb);
        } catch (SecurityException e) {
            showMessage("Bluetooth scan permission missing", ALERT);
            return;
        }
        bleScanning = true;
        render(false);
        handler.postDelayed(() -> {
            try {
                sc.stopScan(scanCb);
            } catch (Exception ignored) {
            }
            bleScanning = false;
            if (screen.equals("btpick")) render(false);
            int n;
            synchronized (bleFound) {
                n = bleFound.size();
            }
            showMessage(n == 0 ? "No BLE devices found. Is the TNC on?" : n + " BLE device" + (n == 1 ? "" : "s") + " found",
                    n == 0 ? ALERT : HOT);
        }, 10_000);
    }

    // ---------------------------------------------------------------- saved routes

    private List<List<String>> routes() {
        List<List<String>> out = new ArrayList<>();
        for (String l : prefs.getString(KEY_ROUTES, DEFAULT_ROUTES).split("\n")) {
            List<String> r = com.bubsgarage.pocketpacket.core.ScriptRunner.parseRoute(l);
            if (r != null) out.add(r);
        }
        return out;
    }

    /** "/r farbbs" runs the first route whose name starts with (or contains) the text. */
    private void runRoute(String name) {
        String n = name.trim().toUpperCase(Locale.US);
        List<String> pick = null;
        for (List<String> r : routes()) if (r.get(0).toUpperCase(Locale.US).startsWith(n)) { pick = r; break; }
        if (pick == null) for (List<String> r : routes()) if (r.get(0).toUpperCase(Locale.US).contains(n)) { pick = r; break; }
        if (pick == null) {
            session().add("No saved route called " + name + " - /r shows the list", TermSession.Kind.ERR);
            return;
        }
        startRoute(pick);
    }

    private void startRoute(List<String> r) {
        TermSession.Target first = TermSession.parseTarget(r.get(1));
        applyRadioSettings();
        String err = PacketMonitor.get().startRoute(this, r.get(0), first, new ArrayList<>(r.subList(2, r.size())), termCall());
        if (err == null) return;
        if (err.equals("START")) {
            startWithPermission();
            return;
        }
        session().add(err, TermSession.Kind.ERR);
        if (err.contains("USB access")) UsbPtt.requestPermission(this);
    }

    private void goTerm() {
        while (!stack.isEmpty() && !screen.equals("term")) screen = stack.pop();
        if (!screen.equals("term")) {
            stack.clear();
            stack.push("main");
            screen = "term";
        }
        render(true);
        scrollToBottom();
    }

    private void buildRoutes(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "SAVED ROUTES", "Tap one: PocketPacket types every hop");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        List<List<String>> list = routes();
        if (list.isEmpty()) c.add(new TermView.Row().add("No routes saved yet.", DIM).noPress());
        int n = 1;
        for (final List<String> r : list) {
            TermView.Tap tap = col -> {
                goTerm();
                startRoute(r);
                render(false);
            };
            TermView.Row head = new TermView.Row().add("[", SEC0, false).add(String.valueOf(n % 10), HOT)
                    .add("] " + fit(r.get(0), W - 4), SEC0);
            head.tap = tap;
            head.pressTok = SEC0;
            c.add(head);
            StringBuilder path = new StringBuilder(r.get(1));
            for (int i = 2; i < r.size(); i++) path.append(" > ").append(r.get(i));
            for (String w : wrap(path.toString(), W - 4)) {
                TermView.Row pr = new TermView.Row().add("    " + w, DIM, false);
                pr.tap = tap;
                pr.pressTok = SEC0;
                c.add(pr);
            }
            n++;
        }
        c.add(new TermView.Row().noPress());
        c.add(button("Add a route", HOT, this::addRoute));
        c.add(button("Edit the list", SEC0, this::editRoutes));
        c.add(new TermView.Row().noPress());
        for (String l : wrap("One per line:  NAME: FIRST STATION > hop > hop. Each hop is what you'd type at the "
                + "node before it. PocketPacket waits for 'Connected to' (or LINK MADE) before the next hop, "
                + "and stops if a node reports a failure. Use 's' on node connects (c nodec s) so a failed hop "
                + "drops you back instead of disconnecting you.", W)) {
            c.add(new TermView.Row().add(l, DIM).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void addRoute() {
        textDialog("ADD A ROUTE", "NAME: FIRST STATION > hop > hop.  Example:  FAR BBS: MYNODE > c 1 nodeb s > "
                        + "c farbbs s > bbs", "", false, false,
                v -> {
                    if (v.trim().isEmpty()) return true;
                    if (com.bubsgarage.pocketpacket.core.ScriptRunner.parseRoute(v) == null) {
                        showMessage("Use NAME: STATION > hop > hop", ALERT);
                        return false;
                    }
                    String cur = prefs.getString(KEY_ROUTES, DEFAULT_ROUTES);
                    if (!cur.isEmpty() && !cur.endsWith("\n")) cur += "\n";
                    prefs.edit().putString(KEY_ROUTES, cur + v.trim() + "\n").apply();
                    render(false);
                    showMessage("Route saved", HOT);
                    return true;
                });
    }

    private void editRoutes() {
        textDialog("SAVED ROUTES", "One per line:  NAME: FIRST STATION > hop > hop.  Lines starting with # are skipped.",
                prefs.getString(KEY_ROUTES, DEFAULT_ROUTES), true, false,
                v -> {
                    prefs.edit().putString(KEY_ROUTES, v).apply();
                    render(false);
                    showMessage(routes().size() + " routes saved", HOT);
                    return true;
                });
    }

    // ---------------------------------------------------------------- BBS message editor

    /** Write a message, then PocketPacket sends S CALL, the subject, the text and /EX at the BBS prompt. */
    private void composeMessage() {
        if (!PacketMonitor.get().link().isConnected()) {
            showMessage("Connect to the BBS first, then MSG", ALERT);
            return;
        }
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.BLACK);
        box.setPadding(dp(8), dp(8), dp(8), dp(8));

        TermView top = new TermView(this, regular, bold);
        List<TermView.Row> tr = new ArrayList<>();
        String title = "NEW MESSAGE  ·  at " + PacketMonitor.get().currentNode();
        tr.add(new TermView.Row().add("╭─ " + fit(title, COLS - 6) + " " + rep('─', Math.max(0, COLS - fit(title, COLS - 6).length() - 5)) + "╮", SEC0));
        for (String w : wrap("Be at the BBS prompt first. Send command is usually S (KPC, many BBSes) "
                + "or SP (BPQ personal).", COLS - 4)) {
            tr.add(new TermView.Row().add("│ ", SEC0).add(pad(w, COLS - 4), SEC0, false).add(" │", SEC0));
        }
        tr.add(new TermView.Row().add("╰" + rep('─', COLS - 2) + "╯", SEC0));
        top.setTheme(theme, false);
        top.setContent(tr, null);
        box.addView(top);

        final EditText cmd = field("Send command", prefs.getString(KEY_MSGCMD, "S"), false, true, 4);
        final EditText to = field("To (call)", "", false, true, 9);
        final EditText subj = field("Subject", "", false, false, 0);
        final EditText body = field("Message", "", true, false, 0);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        half.setMargins(dp(4), dp(6), dp(4), dp(2));
        row.addView(cmd, half);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f);
        wide.setMargins(dp(4), dp(6), dp(4), dp(2));
        row.addView(to, wide);
        box.addView(row);
        LinearLayout.LayoutParams full = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        full.setMargins(dp(4), dp(6), dp(4), dp(2));
        box.addView(subj, full);
        box.addView(body, full);

        TermView buttons = new TermView(this, regular, bold);
        List<TermView.Row> br = new ArrayList<>();
        TermView.Row send = new TermView.Row().add(" ► ", HOT).add("[ SEND ]", HOT);
        send.tap = c -> {
            String t = to.getText().toString().trim().toUpperCase(Locale.US);
            String sj = subj.getText().toString().trim();
            String bd = body.getText().toString();
            String cm = cmd.getText().toString().trim().toUpperCase(Locale.US);
            if (cm.isEmpty()) cm = "S";
            if (!t.matches("[A-Z0-9]{1,6}(-[0-9]{1,2})?(@[A-Z0-9.#]+)?")) {
                showMessage("Put a call sign in To", ALERT);
                return;
            }
            if (sj.isEmpty()) {
                showMessage("Add a subject", ALERT);
                return;
            }
            prefs.edit().putString(KEY_MSGCMD, cm).apply();
            String err = PacketMonitor.get().sendMessage(cm, t, sj, bd);
            if (err != null) {
                showMessage(err, ALERT);
                return;
            }
            d.dismiss();
            goTerm();
        };
        TermView.Row cancel = new TermView.Row().add(" ► ", HOT).add("[ CANCEL ]", DIM);
        cancel.tap = c -> d.dismiss();
        br.add(send);
        br.add(cancel);
        buttons.setTheme(theme, false);
        buttons.setContent(br, null);
        box.addView(buttons);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        d.setContentView(sv);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
        to.requestFocus();
    }

    private EditText field(String hint, String text, boolean multiline, boolean caps, int maxLen) {
        EditText e = new EditText(this);
        e.setTypeface(bold);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setTextColor(theme.color(HOT));
        e.setHintTextColor(theme.color(DIM));
        e.setHint(hint);
        int type = InputType.TYPE_CLASS_TEXT;
        if (caps) type |= InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        if (multiline) type |= InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
        e.setInputType(type);
        if (multiline) {
            e.setMinLines(5);
            e.setMaxLines(10);
            e.setGravity(android.view.Gravity.TOP);
        } else {
            e.setSingleLine(true);
        }
        if (maxLen > 0) e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLen)});
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.BLACK);
        bg.setStroke(dp(2), theme.color(SEC0));
        e.setBackground(bg);
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        e.setText(text);
        return e;
    }

    // ---------------------------------------------------------------- session logs

    private void buildLogs(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "SESSION LOGS", "Every terminal session, newest first");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        List<java.io.File> files = PacketMonitor.get().sessionFiles();
        if (files.isEmpty()) c.add(new TermView.Row().add("No sessions saved yet.", DIM).noPress());
        for (final java.io.File f : files) {
            String n = f.getName().replace(".txt", "");
            // 2026-12-01_2030_MYNODE -> 2026-12-01 20:30  MYNODE
            String label = n;
            String[] p = n.split("_", 3);
            if (p.length == 3 && p[1].length() == 4) label = p[0] + " " + p[1].substring(0, 2) + ":" + p[1].substring(2) + "  " + p[2];
            else if (p.length == 2) label = p[0] + "        " + p[1];
            long kb = (f.length() + 1023) / 1024;
            TermView.Row r = new TermView.Row().add(pad(fit(label, W - 7), W - 7), SEC0, false)
                    .add(String.format(Locale.US, "%5dk", kb), DIM);
            r.tap = col -> go("logview:" + f.getName());
            r.pressTok = SEC0;
            c.add(r);
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private java.io.File logFile(String name) {
        for (java.io.File f : PacketMonitor.get().sessionFiles()) if (f.getName().equals(name)) return f;
        return null;
    }

    private static String readText(java.io.File f) {
        try {
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            return new String(b, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private void buildLogView(List<TermView.Row> rows, List<TermView.Img> imgs, String name) {
        final java.io.File f = logFile(name);
        pageHeader(rows, imgs, "SESSION LOG", name.replace(".txt", ""));
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        if (f == null) {
            c.add(new TermView.Row().add("That log is gone.", DIM).noPress());
            frame(rows, c);
            return;
        }
        c.add(button("Share", HOT, () -> shareLog(f)));
        c.add(button("Save to Downloads", SEC0, () -> saveLog(f)));
        c.add(new TermView.Row().noPress());
        String[] lines = readText(f).split("\n");
        int from = Math.max(0, lines.length - 1500);
        if (from > 0) c.add(new TermView.Row().add("... " + from + " earlier lines (Share has them all)", DIM).noPress());
        for (int i = from; i < lines.length; i++) {
            String l = lines[i];
            if (l.length() < 9) continue;
            String time = l.substring(0, 8);
            String rest = l.length() > 9 ? l.substring(9) : "";
            char k = rest.isEmpty() ? ' ' : rest.charAt(0);
            String text = rest.length() > 2 ? rest.substring(2) : "";
            int tok = k == '>' ? STN : k == '*' ? HOT : k == '!' ? ALERT : k == '~' ? DIM : SUB;
            boolean b = k == '>' || k == '*' || k == '!';
            List<String> parts = wrap(text, W - 6);
            for (int j = 0; j < parts.size(); j++) {
                c.add(new TermView.Row().add(j == 0 ? time.substring(0, 5) + " " : "      ", DIM)
                        .add(parts.get(j), tok, b).noPress());
            }
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void shareLog(java.io.File f) {
        String text = readText(f);
        if (text.length() > 400_000) text = "(older part cut)\n" + text.substring(text.length() - 400_000);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, "PocketPacket session " + f.getName().replace(".txt", ""));
        i.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(i, "Share session log"));
        } catch (Exception e) {
            showMessage("Nothing on this phone can share text", ALERT);
        }
    }

    private void saveLog(java.io.File f) {
        try {
            byte[] data = java.nio.file.Files.readAllBytes(f.toPath());
            String name = "PocketPacket-" + f.getName();
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS);
                Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new java.io.IOException("couldn't create the file");
                try (java.io.OutputStream o = getContentResolver().openOutputStream(uri)) {
                    if (o == null) throw new java.io.IOException("couldn't open the file");
                    o.write(data);
                }
                showMessage("Saved to Downloads/" + name, HOT);
            } else {
                java.io.File out = new java.io.File(getExternalFilesDir(null), name);
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(out)) {
                    o.write(data);
                }
                showMessage("Saved to " + out.getAbsolutePath(), HOT);
            }
        } catch (Exception e) {
            showMessage("Couldn't save: " + e.getMessage(), ALERT);
        }
    }

    // ================================================================ Winlink

    static final String KEY_WCALL = "wlCall";        // Winlink account call (blank = my call without SSID)
    static final String KEY_WPASS = "wlPass";
    static final String KEY_WGATE = "wlGate";        // "N0CALL-10" or "N0CALL-10 via MYNODE"
    static final String KEY_WGRID = "wlGrid";        // blank = from the position

    private WinlinkEngine wl() {
        return WinlinkEngine.get(this);
    }

    String wlCall() {
        String c = prefs.getString(KEY_WCALL, "");
        if (!c.isEmpty()) return c;
        String base = prefs.getString(KEY_CALL, "");
        if (base.isEmpty()) base = termCall();
        int dash = base.indexOf('-');
        return dash > 0 ? base.substring(0, dash) : base;
    }

    private String wlGrid() {
        String g = prefs.getString(KEY_WGRID, "");
        if (!g.isEmpty()) return g;
        android.location.Location l = PacketMonitor.get().aprs.position();
        if (l == null) {
            double[] f = parseLatLon(prefs.getString(KEY_AFIXED, ""));
            if (f != null) return Aprs.maidenhead(f[0], f[1]);
            return "";
        }
        return Aprs.maidenhead(l.getLatitude(), l.getLongitude());
    }

    private WinlinkEngine.Settings wlSettings() {
        WinlinkEngine.Settings s = new WinlinkEngine.Settings();
        s.call = wlCall();
        s.password = prefs.getString(KEY_WPASS, "");
        s.locator = wlGrid();
        TermSession.Target t = TermSession.parseTarget(prefs.getString(KEY_WGATE, ""));
        if (t != null) {
            s.gateway = t.call;
            s.via = t.via;
        }
        return s;
    }

    @Override
    public void onWinlink() {
        runOnUiThread(() -> {
            if (booting) return;
            if (screen.equals("wllog")) {
                boolean atBottom = isAtBottom();
                render(false);
                if (atBottom) scrollToBottom();
            } else if (screen.equals("main") || screen.startsWith("wlbox:")) {
                render(false);
            }
        });
    }

    private void winlinkSection(List<TermView.Row> rows, int sW) {
        WinlinkEngine e = wl();
        WlMailbox mb = e.mailbox;
        int unread = mb.unread();
        boolean busy = e.busy();
        String gate = prefs.getString(KEY_WGATE, "").trim();
        List<TermView.Row> w = new ArrayList<>();
        w.add(item(sW, 1, "Inbox", SEC0, unread > 0 ? "[" + unread + " NEW]" : "[" + mb.count(WlMailbox.INBOX) + "]",
                unread > 0 ? ALERT : HOT, c -> go("wlbox:" + WlMailbox.INBOX)));
        int out = mb.count(WlMailbox.OUTBOX);
        w.add(item(sW, 2, "Outbox", SEC0, "[" + out + "]", out > 0 ? STN : HOT, c -> go("wlbox:" + WlMailbox.OUTBOX)));
        w.add(item(sW, 3, "Sent", SEC0, "[" + mb.count(WlMailbox.SENT) + "]", HOT, c -> go("wlbox:" + WlMailbox.SENT)));
        w.add(item(sW, 4, "New message", SEC0, null, HOT, c -> composeWinlink(null, null, null, null)));
        if (busy) {
            w.add(item(sW, 5, "Session running", HOT, "[VIEW]", HOT, c -> go("wllog")));
        } else {
            w.add(item(sW, 5, "Send/receive by radio", SEC0, gate.isEmpty() ? "set gateway" : fit(gate, 14),
                    gate.isEmpty() ? ALERT : SUB, c -> winlinkRadio()));
            w.add(item(sW, 6, "Send/receive by internet", SEC0, "telnet", SUB, c -> winlinkInternet()));
        }
        w.add(item(sW, 7, "Gateway", SEC0, gate.isEmpty() ? "none" : fit(gate, 16), gate.isEmpty() ? ALERT : SUB, c -> go("gateways")));
        boolean acct = !prefs.getString(KEY_WPASS, "").isEmpty();
        w.add(item(sW, 8, "Winlink account", SEC0, acct ? wlCall() : "set up", acct ? SUB : ALERT, c -> editWinlinkAccount()));
        String res = e.lastResult();
        w.add(item(sW, 9, "Session log", SEC0, res.isEmpty() ? null : fit(res, 16), DIM, c -> go("wllog")));
        AprsLink al = PacketMonitor.get().aprs.winlink;
        w.add(item(sW, 0, "Email by APRS", SEC0, al.busy() ? "[WORKING]" : null, STN, c -> go("wlaprs")));
        section(rows, sW, 'W', "WINLINK", w);
    }

    private void winlinkStatus(List<TermView.Row> st) {
        WinlinkEngine e = wl();
        if (!e.busy()) return;
        String s = e.state() == WinlinkEngine.State.CONNECTING ? "calling " + e.peer()
                : e.state() == WinlinkEngine.State.CLOSING ? "finishing" : "mail with " + e.peer();
        st.add(label("WINLINK").add(fit(s, 28), STN));
    }

    private void winlinkRadio() {
        if (prefs.getString(KEY_WGATE, "").trim().isEmpty()) {
            go("gateways");
            return;
        }
        if (aprsMode()) {
            showMessage("Switch to PACKET mode (and your gateway's frequency) first", ALERT);
            return;
        }
        if (aprsMailInTheWay(this::winlinkRadio)) return;
        String err = wl().startRadio(wlSettings());
        if (err != null) {
            showMessage(err, ALERT);
            if (err.contains("account") || err.contains("password") || err.contains("call sign")) editWinlinkAccount();
            return;
        }
        go("wllog");
    }

    /**
     * A message on its way by APRS is still in the Outbox, where a normal session would send it too. Returns true if
     * the session has to wait, after saying why.
     */
    private boolean aprsMailInTheWay(Runnable anyway) {
        AprsLink l = PacketMonitor.get().aprs.winlink;
        if (l.busy() && l.job() == AprsLink.Job.SEND) {
            showMessage("An email is going out by APRS. Wait for it to finish, or stop it (WINLINK 0)", ALERT);
            return true;
        }
        if (l.state() == AprsLink.State.UNCONFIRMED && !l.mid().equals(aprsMailOk)
                && wl().mailbox.load(WlMailbox.OUTBOX, l.mid()) != null) {
            confirm("The email you sent by APRS was never confirmed, so it may already have gone. It's still in the Outbox and "
                    + "would be sent now too. Go ahead?", () -> {
                aprsMailOk = l.mid();
                anyway.run();
            });
            return true;
        }
        return false;
    }

    private String aprsMailOk = "";          // the unconfirmed message they said can go again

    private void winlinkInternet() {
        if (aprsMailInTheWay(this::winlinkInternet)) return;
        String err = wl().startInternet(wlSettings());
        if (err != null) {
            showMessage(err, ALERT);
            if (err.contains("password") || err.contains("call sign")) editWinlinkAccount();
            return;
        }
        go("wllog");
    }

    static final String KEY_WGATES = "wlGates";      // saved gateways, one per line: CALL-SSID via DIGI # note

    /** The saved gateways. The one in use before this list existed is kept as the first. */
    private List<TermSession.Target> gateways() {
        String saved = prefs.getString(KEY_WGATES, null);
        if (saved == null) {
            String cur = prefs.getString(KEY_WGATE, "").trim();
            saved = cur.isEmpty() ? "" : cur + "\n";
            prefs.edit().putString(KEY_WGATES, saved).apply();
        }
        return TermSession.parseStations(saved);
    }

    private void useGateway(TermSession.Target t) {
        prefs.edit().putString(KEY_WGATE, t.describe()).apply();
        showMessage("Gateway: " + t.describe(), HOT);
        if (!stack.isEmpty()) screen = stack.pop();
        render(false);
    }

    /** WINLINK > Gateway: the saved gateways; tap one to use it. */
    private void buildGateways(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "WINLINK GATEWAYS", "Tap one to use it");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        String cur = prefs.getString(KEY_WGATE, "").trim();
        List<TermSession.Target> list = gateways();
        if (list.isEmpty()) c.add(new TermView.Row().add("No gateways saved yet.", DIM).noPress());
        int n = 1;
        for (final TermSession.Target t : list) {
            boolean on = t.describe().equalsIgnoreCase(cur);
            TermView.Row r = new TermView.Row().add(on ? "►" : " ", HOT).add("[", SEC0, false).add(String.valueOf(n % 10), HOT)
                    .add("] " + pad(t.call, 10), on ? HOT : SEC0)
                    .add(fit(t.via.length > 0 ? "via " + String.join(",", t.via) : "", W - 16), SUB, false);
            r.tap = col -> useGateway(t);
            r.pressTok = SEC0;
            c.add(r);
            if (!t.note.isEmpty()) {
                TermView.Row nr = new TermView.Row().add("     " + fit(t.note, W - 5), DIM, false);
                nr.tap = r.tap;
                nr.pressTok = SEC0;
                c.add(nr);
            }
            n++;
        }
        c.add(new TermView.Row().noPress());
        if (!cur.isEmpty()) c.add(new TermView.Row().add(fit("In use: " + cur, W), STN).noPress());
        c.add(button("Find gateways near me", HOT, this::openFinder));
        c.add(button("Add a gateway", SEC0, this::addGateway));
        c.add(button("Edit the list", SEC0, this::editGateways));
        c.add(new TermView.Row().noPress());
        for (String l : wrap("One per line:  CALL-SSID  via DIGI,DIGI  # note (the frequency is a handy note)", W)) {
            c.add(new TermView.Row().add(l, DIM).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void addGateway() {
        textDialog("ADD A GATEWAY", "The RMS gateway's call sign, for example N0CALL-10. Add \"via\" and "
                        + "digipeaters if you can't reach it direct, and # a note:  N0CALL-10 via MYNODE # 145.050",
                "", false, false, v -> {
                    if (v.trim().isEmpty()) return true;
                    TermSession.Target t = TermSession.parseTarget(v);
                    if (t == null) {
                        showMessage("Use a call sign like N0CALL-10, then optional via and # note", ALERT);
                        return false;
                    }
                    gateways();   // makes sure the list exists
                    String saved = prefs.getString(KEY_WGATES, "");
                    if (!saved.isEmpty() && !saved.endsWith("\n")) saved += "\n";
                    prefs.edit().putString(KEY_WGATES, saved + v.trim() + "\n").putString(KEY_WGATE, t.describe()).apply();
                    if (!screen.equals("gateways")) go("gateways");
                    else render(false);
                    showMessage("Saved and using " + t.describe(), HOT);
                    return true;
                });
    }

    private void editGateways() {
        gateways();
        textDialog("WINLINK GATEWAYS", "One per line:  CALL-SSID  via DIGI,DIGI  # note.  Lines starting with # are skipped.",
                prefs.getString(KEY_WGATES, ""), true, false, v -> {
                    prefs.edit().putString(KEY_WGATES, v).apply();
                    List<TermSession.Target> l = TermSession.parseStations(v);
                    String cur = prefs.getString(KEY_WGATE, "").trim();
                    boolean still = false;
                    for (TermSession.Target t : l) if (t.describe().equalsIgnoreCase(cur)) still = true;
                    if (!still) prefs.edit().putString(KEY_WGATE, l.isEmpty() ? "" : l.get(0).describe()).apply();
                    render(false);
                    showMessage(l.size() + " gateway" + (l.size() == 1 ? "" : "s") + " saved", HOT);
                    return true;
                });
    }

    // ---------------------------------------------------------------- finding a gateway

    static final String KEY_FGRID = "findGrid";      // grid square to search from; blank = this phone's GPS
    static final String KEY_FLAST = "findLast";      // where the GPS last put us: "lat,lon,millis"
    static final String KEY_FFREQ = "findFreq";      // only show gateways on this frequency, in Hz; 0 = all
    private static final int FREQ_MILES = 100;       // the filter page lists the frequencies used this close
    private static final String GW_FILE = "gateways.txt";
    private static final int FIND_PAGE = 25;
    private static final long FIND_FRESH = 10 * 60_000L;
    private GatewayList gwList = null;
    private List<GatewayList.Near> gwNear = null;    // sorted from gwNearAt
    private String gwNearAt = "";
    private int gwShow = FIND_PAGE;
    private boolean gwUpdating = false;
    private android.location.LocationManager findLm = null;       // set while waiting for a position
    private final Runnable findTimeout = () -> {
        if (findLm == null) return;
        stopLocating();
        showMessage("No GPS position yet. Go outside, or type your grid square", ALERT);
        render(false);
    };
    private final android.location.LocationListener findListener = new android.location.LocationListener() {
        @Override
        public void onLocationChanged(android.location.Location l) {
            stopLocating();
            keepPosition(l);
            if (screen.equals("gwfind") || screen.equals("ndfind") || screen.equals("wx")) render(false);
        }

        @Override
        public void onStatusChanged(String p, int s, Bundle b) {
        }

        @Override
        public void onProviderEnabled(String p) {
        }

        @Override
        public void onProviderDisabled(String p) {
        }
    };

    /** The list to search: the downloaded one, or the one in the app if that's newer (after an app update). */
    private GatewayList gatewayList() {
        if (gwList != null) return gwList;
        GatewayList built = null, got = null;
        try (java.io.InputStream in = getAssets().open(GW_FILE)) {
            built = GatewayList.parse(streamText(in));
        } catch (IOException e) {
            android.util.Log.w("PocketPacket", "gateway list in the app", e);
        }
        File f = new File(getFilesDir(), GW_FILE);
        if (f.exists()) {
            try (java.io.InputStream in = new java.io.FileInputStream(f)) {
                got = GatewayList.parse(streamText(in));
            } catch (IOException e) {
                android.util.Log.w("PocketPacket", "downloaded gateway list", e);
            }
        }
        gwList = got != null && (built == null || got.dateSec > built.dateSec) ? got : built;
        return gwList;
    }

    private static String streamText(java.io.InputStream in) throws IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return new String(b.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private void updateGateways() {
        if (gwUpdating) return;
        final GatewayList cur = gatewayList();
        gwUpdating = true;
        showMessage("Getting the newest list ...", HOT);
        render(false);
        final String ua = "PocketPacket/" + versionName() + " (Android)";
        final File dest = new File(getFilesDir(), GW_FILE);
        new Thread(() -> {
            GatewayList l = null;
            String err = null;
            boolean newer = false;
            try {
                l = GatewayList.download(ua);
                newer = cur == null || l.dateSec > cur.dateSec;
                if (newer) {
                    File part = new File(dest.getPath() + ".part");
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(part)) {
                        out.write(l.save().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    if (!part.renameTo(dest)) throw new IOException("couldn't save the list");
                }
            } catch (java.net.UnknownHostException e) {
                err = "no internet";
            } catch (Exception e) {
                err = e.getMessage() == null ? "no internet?" : e.getMessage();
            }
            final GatewayList list = l;
            final String error = err;
            final boolean isNewer = newer;
            runOnUiThread(() -> {
                gwUpdating = false;
                if (isFinishing() || isDestroyed()) return;
                if (error != null) {
                    showMessage("List not updated: " + error + ". The one you have still works", ALERT);
                } else if (isNewer) {
                    gwList = list;
                    gwNearAt = "";
                    showMessage("Gateway list updated: " + day(list.dateSec), HOT);
                } else {
                    showMessage("You already have the newest list (" + day(cur.dateSec) + ")", HOT);
                }
                if (!booting) render(false);
            });
        }, "gateway-list").start();
    }

    /** "Dec 6, 2026" */
    private static String day(long sec) {
        return new SimpleDateFormat("MMM d, yyyy", Locale.US).format(new Date(sec * 1000));
    }

    private static String listAge(long sec) {
        long d = Math.max(0, (System.currentTimeMillis() / 1000 - sec) / 86400);
        return d == 0 ? "today" : d == 1 ? "1 day old" : d + " days old";
    }

    private void openFinder() {
        gwShow = FIND_PAGE;
        go("gwfind");
        if (prefs.getString(KEY_FGRID, "").isEmpty()) {
            double[] p = lastPosition();
            if (p == null || System.currentTimeMillis() - p[2] > FIND_FRESH) locate();
        }
    }

    /** {lat, lon, millis} from the last GPS position, or null. */
    private double[] lastPosition() {
        String[] p = prefs.getString(KEY_FLAST, "").split(",");
        if (p.length != 3) return null;
        try {
            return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void keepPosition(android.location.Location l) {
        prefs.edit().putString(KEY_FLAST, String.format(Locale.US, "%.4f,%.4f,%d", l.getLatitude(), l.getLongitude(),
                l.getTime() > 0 ? l.getTime() : System.currentTimeMillis())).apply();
    }

    /** One position from whichever source answers first. Its own request, so it works in packet mode too. */
    private void locate() {
        if (findLm != null) return;
        if (!locationOk()) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_FIND);
            return;
        }
        android.location.LocationManager lm = (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
        if (lm == null) return;
        String[] ps = Build.VERSION.SDK_INT >= 31
                ? new String[]{android.location.LocationManager.FUSED_PROVIDER, android.location.LocationManager.GPS_PROVIDER,
                android.location.LocationManager.NETWORK_PROVIDER}
                : new String[]{android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER};
        android.location.Location best = null;
        boolean any = false;
        for (String p : ps) {
            try {
                if (!lm.isProviderEnabled(p)) continue;
                android.location.Location l = lm.getLastKnownLocation(p);
                if (l != null && System.currentTimeMillis() - l.getTime() < FIND_FRESH
                        && (best == null || l.getTime() > best.getTime())) best = l;
                lm.requestLocationUpdates(p, 1000, 0, findListener, Looper.getMainLooper());
                any = true;
            } catch (SecurityException | IllegalArgumentException e) {
                // this source isn't allowed or isn't there: the others still run
            }
        }
        if (best != null) {
            lm.removeUpdates(findListener);
            keepPosition(best);
        } else if (any) {
            findLm = lm;
            handler.postDelayed(findTimeout, 45_000);
        } else {
            showMessage("Location is off on this phone. Turn it on, or type your grid square", ALERT);
        }
        render(false);
    }

    private void stopLocating() {
        handler.removeCallbacks(findTimeout);
        if (findLm != null) findLm.removeUpdates(findListener);
        findLm = null;
    }

    private void buildGwFind(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "FIND A GATEWAY", "Nearest first · tap one");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        GatewayList list = gatewayList();
        String grid = prefs.getString(KEY_FGRID, "");
        double[] at = grid.isEmpty() ? lastPosition() : GatewayList.gridCenter(grid);

        kv(c, "FROM", grid.isEmpty() ? gpsText(at) : "grid " + grid, at == null ? ALERT : HOT);
        final long only = prefs.getLong(KEY_FFREQ, 0);
        kv(c, "SHOWING", only > 0 ? "only " + GatewayList.mhz(only) + " MHz" : "all frequencies", only > 0 ? ALERT : SEC0);
        if (list != null) kv(c, "LIST", day(list.dateSec) + " (" + listAge(list.dateSec) + ")", SEC0);
        c.add(new TermView.Row().noPress());
        c.add(button("Filter by frequency", HOT, () -> go("gwfreq")));
        if (only > 0) c.add(button("Show all frequencies", SEC0, () -> filterFrequency(0)));
        c.add(button(grid.isEmpty() ? "Refresh my GPS position" : "Use my GPS position", SEC0, () -> {
            prefs.edit().remove(KEY_FGRID).apply();
            gwShow = FIND_PAGE;
            locate();
            render(false);
        }));
        c.add(button("Type a grid square", SEC0, this::editFindGrid));
        c.add(button(gwUpdating ? "Updating the list ..." : "Update the list (internet)", SEC0, this::updateGateways));
        c.add(new TermView.Row().noPress());

        if (list == null) {
            for (String l : wrap("The gateway list couldn't be read. Update it while you're online.", W)) {
                c.add(new TermView.Row().add(l, ALERT).noPress());
            }
        } else if (at == null) {
            for (String l : wrap("Waiting for a position. No GPS? Type your grid square, like DM13 or DM13kd.", W)) {
                c.add(new TermView.Row().add(l, DIM).noPress());
            }
            c.add(new TermView.Row().noPress());
        } else {
            List<GatewayList.Near> shown = GatewayList.onFrequency(nearFrom(list, at), only);
            if (shown.isEmpty()) {
                for (String l : wrap("No gateway in the list is on " + GatewayList.mhz(only) + " MHz.", W)) {
                    c.add(new TermView.Row().add(l, ALERT).noPress());
                }
            }
            List<TermSession.Target> saved = gateways();
            int n = Math.min(gwShow, shown.size());
            for (GatewayList.Near x : shown.subList(0, n)) {
                final GatewayList.Gateway g = x.gw;
                TermView.Row r1 = new TermView.Row().add(pad(g.call, 11), STN, true)
                        .add(pad(g.mhz(), 10), HOT)
                        .add(pad(GatewayList.distance(x.miles), 9), SEC0)
                        .add(pad(Aprs.compass(x.bearing), 3), SUB);
                TermView.Row r2 = new TermView.Row().add(pad("  last reported " + day(g.lastSec), W - 6), DIM, false)
                        .add(GatewayList.isSaved(saved, g) ? "SAVED" : "", HOT);
                r1.tap = col -> go("gw:" + g.hz + ":" + g.call);
                r2.tap = r1.tap;
                r1.pressTok = SEC0;
                r2.pressTok = SEC0;
                c.add(r1);
                c.add(r2);
            }
            c.add(new TermView.Row().noPress());
            if (n < shown.size()) c.add(button("Show more (" + n + " of " + shown.size() + ")", HOT, () -> {
                gwShow += FIND_PAGE;
                render(false);
            }));
            c.add(new TermView.Row().noPress());
        }
        for (String l : wrap("1200 baud packet gateways open to everyone: the ones PocketPacket can call. Works with no "
                + "internet. \"Last reported\" is as of the list's date, so a gateway may have gone off the air since. "
                + "Near doesn't always mean reachable: hills and antennas matter more than miles.", W)) {
            c.add(new TermView.Row().add(l, DIM, false).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    /** The last GPS position in words: "GPS DM13JC, 25 min ago". */
    private String gpsText(double[] at) {
        if (at == null) return findLm != null ? "looking for GPS ..." : "no position yet";
        long old = System.currentTimeMillis() - (long) at[2];
        return "GPS " + Aprs.maidenhead(at[0], at[1]).toUpperCase(Locale.US)
                + (findLm != null ? ", updating ..." : old > FIND_FRESH ? ", " + shortAge(old) + " ago" : "");
    }

    /** Every gateway sorted from this spot, worked out once for each position and list. */
    private List<GatewayList.Near> nearFrom(GatewayList list, double[] at) {
        String key = at[0] + "," + at[1];
        if (gwNear == null || !key.equals(gwNearAt)) {
            gwNear = list.near(at[0], at[1]);
            gwNearAt = key;
        }
        return gwNear;
    }

    private void filterFrequency(long hz) {
        prefs.edit().putLong(KEY_FFREQ, hz).apply();
        gwShow = FIND_PAGE;
        if (screen.equals("gwfreq") && !stack.isEmpty()) screen = stack.pop();
        render(true);
    }

    /** Pick the frequency to show: the ones in use close by, or type one. */
    private void buildGwFreq(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "FILTER BY FREQUENCY", "Tap the one to show");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        final long only = prefs.getLong(KEY_FFREQ, 0);
        c.add(button("All frequencies", only > 0 ? SEC0 : HOT, () -> filterFrequency(0)));
        c.add(button("Type a frequency", SEC0, () -> typeFrequency(only, this::filterFrequency)));
        c.add(new TermView.Row().noPress());
        GatewayList list = gatewayList();
        String grid = prefs.getString(KEY_FGRID, "");
        double[] at = grid.isEmpty() ? lastPosition() : GatewayList.gridCenter(grid);
        if (list != null && at != null) {
            java.util.Map<Long, Integer> used = GatewayList.frequencies(nearFrom(list, at), FREQ_MILES);
            c.add(new TermView.Row().add(used.isEmpty() ? "No gateways within " + FREQ_MILES + " miles"
                    : "In use within " + FREQ_MILES + " miles:", DIM).noPress());
            for (java.util.Map.Entry<Long, Integer> e : used.entrySet()) {
                final long hz = e.getKey();
                boolean on = hz == only;
                TermView.Row r = new TermView.Row().add(on ? " ► " : "   ", HOT)
                        .add(pad(GatewayList.mhz(hz) + " MHz", 16), on ? HOT : STN)
                        .add(e.getValue() + (e.getValue() == 1 ? " gateway" : " gateways"), SUB, false);
                r.tap = col -> filterFrequency(hz);
                r.pressTok = SEC0;
                c.add(r);
            }
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private interface Hz {
        void set(long hz);
    }

    private void typeFrequency(long cur, Hz use) {
        textDialog("SHOW ONE FREQUENCY", "In MHz, for example 145.050. Blank shows every frequency.",
                cur > 0 ? GatewayList.mhz(cur) : "", false, false, v -> {
                    long hz = v.isEmpty() ? 0 : GatewayList.parseMhz(v);
                    if (hz < 0) {
                        showMessage("Type a VHF or UHF packet frequency in MHz, like 145.050", ALERT);
                        return false;
                    }
                    use.set(hz);
                    return true;
                });
    }

    private void editFindGrid() {
        textDialog("SEARCH FROM A GRID SQUARE", "Your grid square, 4 or 6 characters, like DM13 or DM13KD. "
                        + "Blank goes back to the phone's GPS.",
                prefs.getString(KEY_FGRID, ""), false, true, v -> {
                    if (!v.isEmpty() && GatewayList.gridCenter(v) == null) {
                        showMessage("Grid squares look like DM13 or DM13KD", ALERT);
                        return false;
                    }
                    stopLocating();
                    gwShow = FIND_PAGE;
                    ndShow = FIND_PAGE;
                    prefs.edit().putString(KEY_FGRID, v).apply();
                    if (v.isEmpty()) locate();
                    render(true);
                    return true;
                });
    }

    /** One gateway: "gw:145050000:N0CALL-10". */
    private void buildGwDetail(List<TermView.Row> rows, List<TermView.Img> imgs, String arg) {
        int colon = arg.indexOf(':');
        String call = arg.substring(colon + 1);
        long hz = Long.parseLong(arg.substring(0, colon));
        GatewayList list = gatewayList();
        final GatewayList.Gateway g = list == null ? null : list.find(call, hz);
        pageHeader(rows, imgs, call, g == null ? "No longer in the list" : "Winlink gateway");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        if (g != null) {
            kv(c, "FREQUENCY", g.mhz() + " MHz (" + g.band() + ")", HOT);
            if (gwNear != null) {
                for (GatewayList.Near x : gwNear) {
                    if (x.gw != g) continue;
                    kv(c, "DISTANCE", GatewayList.distance(x.miles), SEC0);
                    kv(c, "DIRECTION", Aprs.compass(x.bearing) + ", " + x.bearing + "°", SEC0);
                }
            }
            kv(c, "GRID", g.grid, SEC0);
            kv(c, "REPORTED", new SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(new Date(g.lastSec * 1000)), SEC0);
            kv(c, "LIST", day(list.dateSec) + " (" + listAge(list.dateSec) + ")", DIM);
            if (!g.allDay()) kv(c, "HOURS", g.hours + " (as its operator listed them)", ALERT);
            c.add(new TermView.Row().noPress());
            c.add(button("Connect: send/receive mail", HOT, () -> connectGateway(g)));
            if (GatewayList.isSaved(gateways(), g)) {
                c.add(new TermView.Row().add(" ✓ ", HOT).add("In your saved gateways", STN).noPress());
            } else {
                c.add(button("Save to my gateways", SEC0, () -> saveGateway(g)));
            }
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void saveGateway(GatewayList.Gateway g) {
        gateways();   // makes sure the list exists
        String saved = prefs.getString(KEY_WGATES, "");
        if (!saved.isEmpty() && !saved.endsWith("\n")) saved += "\n";
        SharedPreferences.Editor e = prefs.edit().putString(KEY_WGATES, saved + GatewayList.savedLine(g) + "\n");
        boolean first = prefs.getString(KEY_WGATE, "").trim().isEmpty();
        if (first) e.putString(KEY_WGATE, g.call);
        e.apply();
        render(false);
        showMessage("Saved " + g.call + (first ? " and using it" : " to your gateways"), HOT);
    }

    private void connectGateway(GatewayList.Gateway g) {
        if (wl().busy()) {
            showMessage("A Winlink session is already running", ALERT);
            return;
        }
        if (aprsMode()) {
            showMessage("Switch to PACKET mode first (the MODE switch on the main screen)", ALERT);
            return;
        }
        if (!PacketMonitor.get().isRunning()) {
            showMessage("Start the monitor first (MONITOR 1), then connect", ALERT);
            return;
        }
        tuneDialog(g.mhz() + " MHz", g.call, () -> {
            gateways();   // makes sure the list exists before the gateway in use changes
            prefs.edit().putString(KEY_WGATE, g.call).apply();
            winlinkRadio();
        });
    }

    // ---------------------------------------------------------------- finding a packet node

    static final String KEY_NDFREQ = "nodeFreq";     // only show nodes on this frequency, in Hz; 0 = all
    private static final String ND_FILE = "nodes.txt";
    private NodeList ndList = null;
    private List<NodeList.Near> ndNear = null;       // sorted from ndNearAt
    private String ndNearAt = "";
    private int ndShow = FIND_PAGE;
    private boolean ndUpdating = false;

    /** The list to search: the downloaded one, or the one in the app if that was made later (after an app update). */
    private NodeList nodeList() {
        if (ndList != null) return ndList;
        NodeList built = null, got = null;
        try (java.io.InputStream in = getAssets().open(ND_FILE)) {
            built = NodeList.parse(streamText(in));
        } catch (IOException e) {
            android.util.Log.w("PocketPacket", "node list in the app", e);
        }
        File f = new File(getFilesDir(), ND_FILE);
        if (f.exists()) {
            try (java.io.InputStream in = new java.io.FileInputStream(f)) {
                got = NodeList.parse(streamText(in));
            } catch (IOException e) {
                android.util.Log.w("PocketPacket", "downloaded node list", e);
            }
        }
        ndList = got != null && (built == null || got.madeSec > built.madeSec) ? got : built;
        return ndList;
    }

    private void updateNodes() {
        if (ndUpdating) return;
        final NodeList cur = nodeList();
        ndUpdating = true;
        showMessage("Getting the newest list ...", HOT);
        render(false);
        final String ua = "PocketPacket/" + versionName() + " (Android)";
        final File dest = new File(getFilesDir(), ND_FILE);
        new Thread(() -> {
            NodeList l = null;
            String err = null;
            boolean newer = false;
            try {
                l = NodeList.download(ua);
                newer = cur == null || l.madeSec > cur.madeSec;
                if (newer) {
                    File part = new File(dest.getPath() + ".part");
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(part)) {
                        out.write(l.save().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    if (!part.renameTo(dest)) throw new IOException("couldn't save the list");
                }
            } catch (java.net.UnknownHostException e) {
                err = "no internet";
            } catch (Exception e) {
                err = e.getMessage() == null ? "no internet?" : e.getMessage();
            }
            final NodeList list = l;
            final String error = err;
            final boolean isNewer = newer;
            runOnUiThread(() -> {
                ndUpdating = false;
                if (isFinishing() || isDestroyed()) return;
                if (error != null) {
                    showMessage("List not updated: " + error + (cur == null ? "" : ". The one you have still works"), ALERT);
                } else if (isNewer) {
                    ndList = list;
                    ndNearAt = "";
                    showMessage("Node list updated: " + day(list.dateSec), HOT);
                } else {
                    showMessage("You already have the newest list (" + day(cur.dateSec) + ")", HOT);
                }
                if (!booting) render(false);
            });
        }, "node-list").start();
    }

    private void openNodeFinder() {
        ndShow = FIND_PAGE;
        go("ndfind");
        if (prefs.getString(KEY_FGRID, "").isEmpty()) {
            double[] p = lastPosition();
            if (p == null || System.currentTimeMillis() - p[2] > FIND_FRESH) locate();
        }
    }

    private void buildNodeFind(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "FIND A NODE", "Nearest first · tap one");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        NodeList list = nodeList();
        String grid = prefs.getString(KEY_FGRID, "");
        double[] at = grid.isEmpty() ? lastPosition() : GatewayList.gridCenter(grid);
        kv(c, "FROM", grid.isEmpty() ? gpsText(at) : "grid " + grid, at == null ? ALERT : HOT);
        final long only = prefs.getLong(KEY_NDFREQ, 0);
        kv(c, "SHOWING", only > 0 ? "only " + GatewayList.mhz(only) + " MHz" : "all frequencies", only > 0 ? ALERT : SEC0);
        if (list != null) kv(c, "LIST", day(list.dateSec) + " (" + listAge(list.dateSec) + ")", SEC0);
        c.add(new TermView.Row().noPress());
        c.add(button("Filter by frequency", HOT, () -> go("ndfreq")));
        if (only > 0) c.add(button("Show all frequencies", SEC0, () -> filterNodes(0)));
        c.add(button(grid.isEmpty() ? "Refresh my GPS position" : "Use my GPS position", SEC0, () -> {
            prefs.edit().remove(KEY_FGRID).apply();
            ndShow = FIND_PAGE;
            locate();
            render(false);
        }));
        c.add(button("Type a grid square", SEC0, this::editFindGrid));
        c.add(button(ndUpdating ? "Updating the list ..." : "Update the list (internet)", SEC0, this::updateNodes));
        c.add(new TermView.Row().noPress());

        if (list == null) {
            for (String l : wrap("There's no node list on this phone yet. Tap Update the list while you're online.", W)) {
                c.add(new TermView.Row().add(l, ALERT).noPress());
            }
            c.add(new TermView.Row().noPress());
        } else if (at == null) {
            for (String l : wrap("Waiting for a position. No GPS? Type your grid square, like DM13 or DM13kd.", W)) {
                c.add(new TermView.Row().add(l, DIM).noPress());
            }
            c.add(new TermView.Row().noPress());
        } else {
            List<NodeList.Near> shown = NodeList.onFrequency(nodesFrom(list, at), only);
            if (shown.isEmpty()) {
                for (String l : wrap("No node in the list is on " + GatewayList.mhz(only) + " MHz.", W)) {
                    c.add(new TermView.Row().add(l, ALERT).noPress());
                }
            }
            List<TermSession.Target> saved = stations();
            int n = Math.min(ndShow, shown.size());
            for (NodeList.Near x : shown.subList(0, n)) {
                final NodeList.Node d = x.node;
                TermView.Row r1 = new TermView.Row().add(pad(d.call, 11), STN, true)
                        .add(pad(d.mhz(), 10), HOT)
                        .add(pad(GatewayList.distance(x.miles), 9), SEC0)
                        .add(pad(Aprs.compass(x.bearing), 3), SUB);
                String as = d.asOfText();
                TermView.Row r2 = new TermView.Row().add(pad("  " + d.kind + (as.isEmpty() ? "" : " · " + as), W - 6), DIM, false)
                        .add(NodeList.isSaved(saved, d) ? "SAVED" : "", HOT);
                r1.tap = col -> go("nd:" + d.hz + ":" + d.grid + ":" + d.call);
                r2.tap = r1.tap;
                r1.pressTok = SEC0;
                r2.pressTok = SEC0;
                c.add(r1);
                c.add(r2);
            }
            c.add(new TermView.Row().noPress());
            if (n < shown.size()) c.add(button("Show more (" + n + " of " + shown.size() + ")", HOT, () -> {
                ndShow += FIND_PAGE;
                render(false);
            }));
            c.add(new TermView.Row().noPress());
        }
        for (String l : wrap("From the Nationwide Amateur Radio Packet Directory by Chris Lance WW2BSA. Works with "
                + "no internet. The month is when that entry was last updated: older ones may be off the air. Positions aren't exact, and "
                + "near doesn't always mean reachable. Winlink gateways have their own finder (WINLINK 7).", W)) {
            c.add(new TermView.Row().add(l, DIM, false).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    /** Every node sorted from this spot, worked out once for each position and list. */
    private List<NodeList.Near> nodesFrom(NodeList list, double[] at) {
        String key = at[0] + "," + at[1];
        if (ndNear == null || !key.equals(ndNearAt)) {
            ndNear = list.near(at[0], at[1]);
            ndNearAt = key;
        }
        return ndNear;
    }

    private void filterNodes(long hz) {
        prefs.edit().putLong(KEY_NDFREQ, hz).apply();
        ndShow = FIND_PAGE;
        if (screen.equals("ndfreq") && !stack.isEmpty()) screen = stack.pop();
        render(true);
    }

    /** Pick the frequency to show: the ones in use close by, or type one. */
    private void buildNodeFreq(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "FILTER BY FREQUENCY", "Tap the one to show");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        final long only = prefs.getLong(KEY_NDFREQ, 0);
        c.add(button("All frequencies", only > 0 ? SEC0 : HOT, () -> filterNodes(0)));
        c.add(button("Type a frequency", SEC0, () -> typeFrequency(only, this::filterNodes)));
        c.add(new TermView.Row().noPress());
        NodeList list = nodeList();
        String grid = prefs.getString(KEY_FGRID, "");
        double[] at = grid.isEmpty() ? lastPosition() : GatewayList.gridCenter(grid);
        if (list != null && at != null) {
            java.util.Map<Long, Integer> used = NodeList.frequencies(nodesFrom(list, at), FREQ_MILES);
            c.add(new TermView.Row().add(used.isEmpty() ? "No nodes within " + FREQ_MILES + " miles"
                    : "In use within " + FREQ_MILES + " miles:", DIM).noPress());
            for (java.util.Map.Entry<Long, Integer> e : used.entrySet()) {
                final long hz = e.getKey();
                boolean on = hz == only;
                TermView.Row r = new TermView.Row().add(on ? " ► " : "   ", HOT)
                        .add(pad(GatewayList.mhz(hz) + " MHz", 16), on ? HOT : STN)
                        .add(e.getValue() + (e.getValue() == 1 ? " node" : " nodes"), SUB, false);
                r.tap = col -> filterNodes(hz);
                r.pressTok = SEC0;
                c.add(r);
            }
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    /** One node: "nd:145050000:DM13JC:N0CALL-7". */
    private void buildNodeDetail(List<TermView.Row> rows, List<TermView.Img> imgs, String arg) {
        String[] p = arg.split(":", 3);
        final String call = p[2];
        NodeList list = nodeList();
        final NodeList.Node d = list == null ? null : list.find(call, Long.parseLong(p[0]), p[1]);
        pageHeader(rows, imgs, call, d == null ? "No longer in the list" : d.kind);
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        if (d != null) {
            kv(c, "FREQUENCY", d.mhz() + " MHz (" + d.band() + ")", HOT);
            if (ndNear != null) {
                for (NodeList.Near x : ndNear) {
                    if (x.node != d) continue;
                    kv(c, "DISTANCE", GatewayList.distance(x.miles), SEC0);
                    kv(c, "DIRECTION", Aprs.compass(x.bearing) + ", " + x.bearing + "°", SEC0);
                }
            }
            kv(c, "GRID", d.grid, SEC0);
            kv(c, "ENTRY", d.asOfText().isEmpty() ? "no date given" : "as of " + d.asOfText(), SEC0);
            for (String[] n : d.names) if (n[1].equals("digipeater")) kv(c, "DIGI", n[0] + " (connect to others via it)", SEC0);
            kv(c, "LIST", day(list.dateSec) + " (" + listAge(list.dateSec) + ")", DIM);
            c.add(new TermView.Row().noPress());
            c.add(button("Connect: c " + d.call, HOT, () -> connectNode(d, d.call)));
            for (final String[] n : d.names) {
                if (!n[1].equals("digipeater")) c.add(button("Connect: c " + n[0] + (n[1].isEmpty() ? "" : " (" + n[1] + ")"), SEC0, () -> connectNode(d, n[0])));
            }
            if (NodeList.isSaved(stations(), d)) {
                c.add(new TermView.Row().add(" ✓ ", HOT).add("In your saved stations", STN).noPress());
            } else {
                c.add(button("Save to my stations", SEC0, () -> saveNode(d)));
            }
            c.add(new TermView.Row().noPress());
            for (String l : wrap((d.call.indexOf('-') < 0 ? "The directory doesn't give an SSID for this call. If it doesn't answer, try "
                    + (d.names.isEmpty() ? "it with one, like " + d.call + "-1 or -7, in the terminal. " : "one of its other names. ") : "")
                    + "PocketPacket works at 1200 baud; the directory doesn't always say what speed a frequency uses.", W)) {
                c.add(new TermView.Row().add(l, DIM, false).noPress());
            }
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void saveNode(NodeList.Node d) {
        String cur = prefs.getString(KEY_STATIONS, DEFAULT_STATIONS);
        if (!cur.isEmpty() && !cur.endsWith("\n")) cur += "\n";
        prefs.edit().putString(KEY_STATIONS, cur + NodeList.savedLine(d) + "\n").apply();
        render(false);
        showMessage("Saved " + d.call + " to your stations", HOT);
    }

    private void connectNode(NodeList.Node d, String name) {
        final TermSession.Target t = TermSession.parseTarget(name);
        if (t == null) return;
        if (aprsMode()) {
            showMessage("Switch to PACKET mode first (the MODE switch on the main screen)", ALERT);
            return;
        }
        if (!PacketMonitor.get().isRunning()) {
            showMessage("Start the monitor first (MONITOR 1), then connect", ALERT);
            return;
        }
        if (!PacketMonitor.get().link().isIdle()) {
            showMessage("Already connected. Disconnect first (/d in the terminal)", ALERT);
            return;
        }
        tuneDialog(d.mhz() + " MHz", name, () -> connectInTerminal(t));
    }

    /** Says what to set the radio to, and only goes on when the user says it's done. */
    private void tuneDialog(String freq, String who, Runnable ready) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCanceledOnTouchOutside(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.BLACK);
        int p = dp(8);
        box.setPadding(p, p, p, p);

        final int inner = COLS - 4;
        List<TermView.Row> body = new ArrayList<>();
        body.add(new TermView.Row());
        body.add(boxCenter(" ▲ SET THE RADIO FREQUENCY ▲ ", ALERT, true, inner));
        body.add(new TermView.Row());
        body.add(boxCenter("To call " + who + ", tune to", SUB, false, inner));
        body.add(boxCenter(" " + freq + " ", HOT, true, inner));
        body.add(new TermView.Row());
        for (String w : wrap("FM, simplex (no offset), no tone. PocketPacket transmits on whatever the radio is tuned to.", inner)) {
            body.add(new TermView.Row().add(w, SEC0, false));
        }
        body.add(new TermView.Row());
        List<TermView.Row> tr = new ArrayList<>();
        tr.add(new TermView.Row().add("╔" + rep('═', COLS - 2) + "╗", ALERT));
        for (TermView.Row c : body) {
            TermView.Row r = new TermView.Row().add("║ ", ALERT);
            r.spans.addAll(c.spans);
            r.add(spaces(Math.max(0, inner - c.length())), SEC0).add(" ║", ALERT);
            tr.add(r.noPress());
        }
        tr.add(new TermView.Row().add("╚" + rep('═', COLS - 2) + "╝", ALERT));
        TermView top = new TermView(this, regular, bold);
        top.setTheme(theme, false);
        top.setContent(tr, null);
        box.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TermView buttons = new TermView(this, regular, bold);
        List<TermView.Row> br = new ArrayList<>();
        br.add(new TermView.Row().noPress());
        TermView.Row ok = new TermView.Row().add(" ► ", HOT).add("[ RADIO IS SET: CONNECT ]", HOT);
        ok.tap = c -> {
            d.dismiss();
            ready.run();
        };
        TermView.Row no = new TermView.Row().add(" ► ", HOT).add("[ CANCEL ]", DIM);
        no.tap = c -> d.dismiss();
        br.add(ok);
        br.add(no);
        buttons.setTheme(theme, false);
        buttons.setContent(br, null);
        box.addView(buttons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.BLACK);
            bg.setStroke(dp(3), theme.color(ALERT));
            w.setBackgroundDrawable(bg);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        d.show();
    }

    private void editWinlinkAccount() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.BLACK);
        box.setPadding(dp(8), dp(8), dp(8), dp(8));
        TermView top = new TermView(this, regular, bold);
        List<TermView.Row> tr = new ArrayList<>();
        tr.add(new TermView.Row().add("╭─ WINLINK ACCOUNT " + rep('─', COLS - 21) + "╮", SEC0));
        for (String w : wrap("Your Winlink call sign (usually without an SSID) and the password for your "
                + "Winlink account. The password is never sent over the air: PocketPacket answers the "
                + "gateway's login challenge with a code made from it. Grid square: blank uses your "
                + "position.", COLS - 4)) {
            tr.add(new TermView.Row().add("│ ", SEC0).add(pad(w, COLS - 4), SEC0, false).add(" │", SEC0));
        }
        tr.add(new TermView.Row().add("╰" + rep('─', COLS - 2) + "╯", SEC0));
        top.setTheme(theme, false);
        top.setContent(tr, null);
        box.addView(top);
        LinearLayout.LayoutParams full = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        full.setMargins(dp(4), dp(6), dp(4), dp(2));
        final EditText call = field("Winlink call sign", wlCall(), false, true, 9);
        final EditText pass = field("Winlink password", prefs.getString(KEY_WPASS, ""), false, false, 0);
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setTypeface(bold);
        final EditText grid = field("Grid square (blank = from position: " + wlGrid() + ")",
                prefs.getString(KEY_WGRID, ""), false, false, 6);
        box.addView(call, full);
        box.addView(pass, full);
        box.addView(grid, full);
        TermView buttons = new TermView(this, regular, bold);
        List<TermView.Row> br = new ArrayList<>();
        TermView.Row show = new TermView.Row().add(" ► ", HOT).add("[ SHOW PASSWORD ]", SEC0);
        show.tap = c -> {
            pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
            pass.setTypeface(bold);
        };
        TermView.Row save = new TermView.Row().add(" ► ", HOT).add("[ SAVE ]", HOT);
        save.tap = c -> {
            String cl = call.getText().toString().trim().toUpperCase(Locale.US);
            String pw = pass.getText().toString();
            String gr = grid.getText().toString().trim();
            if (!cl.matches(TermSession.CALL_RX)) {
                showMessage("Use a call sign like N0CALL", ALERT);
                return;
            }
            if (!gr.isEmpty() && !gr.matches("(?i)[A-R]{2}[0-9]{2}([A-X]{2})?")) {
                showMessage("Grid squares look like DM13 or DM13kd", ALERT);
                return;
            }
            if (gr.length() == 6) gr = gr.substring(0, 4).toUpperCase(Locale.US) + gr.substring(4).toLowerCase(Locale.US);
            else gr = gr.toUpperCase(Locale.US);
            prefs.edit().putString(KEY_WCALL, cl).putString(KEY_WPASS, pw).putString(KEY_WGRID, gr).apply();
            d.dismiss();
            render(false);
            showMessage(pw.isEmpty() ? "Saved, but there's no password yet" : "Winlink account saved", pw.isEmpty() ? ALERT : HOT);
        };
        TermView.Row cancel = new TermView.Row().add(" ► ", HOT).add("[ CANCEL ]", DIM);
        cancel.tap = c -> d.dismiss();
        br.add(show);
        br.add(save);
        br.add(cancel);
        buttons.setTheme(theme, false);
        buttons.setContent(br, null);
        box.addView(buttons);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        d.setContentView(sv);
        Window win = d.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
        (pass.getText().length() == 0 ? pass : call).requestFocus();
    }

    // ---------------------------------------------------------------- folders

    private static String folderTitle(String f) {
        switch (f) {
            case WlMailbox.INBOX: return "INBOX";
            case WlMailbox.OUTBOX: return "OUTBOX";
            case WlMailbox.SENT: return "SENT";
            default: return "ARCHIVE";
        }
    }

    private String shortDate(long t) {
        if (t <= 0) return "";
        long age = System.currentTimeMillis() - t;
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(age < 20 * 3600_000L ? "HH:mm" : "MMM d", Locale.US);
        return f.format(new java.util.Date(t));
    }

    private void buildWlBox(List<TermView.Row> rows, List<TermView.Img> imgs, final String folder) {
        WlMailbox mb = wl().mailbox;
        List<WlMailbox.Entry> list = mb.list(folder);
        String desc = folder.equals(WlMailbox.OUTBOX) ? "Goes out at the next send/receive"
                : folder.equals(WlMailbox.INBOX) ? wlCall() + "@winlink.org" : list.size() + " messages";
        pageHeader(rows, imgs, "WINLINK " + folderTitle(folder), desc);
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        if (folder.equals(WlMailbox.INBOX) || folder.equals(WlMailbox.OUTBOX)) {
            c.add(button("New message", HOT, () -> composeWinlink(null, null, null, null)));
            if (!wl().busy()) {
                c.add(button("Send/receive by radio", SEC0, this::winlinkRadio));
                c.add(button("Send/receive by internet", SEC0, this::winlinkInternet));
            } else {
                c.add(button("Session running: view", STN, () -> go("wllog")));
            }
            c.add(new TermView.Row().noPress());
        }
        if (list.isEmpty()) c.add(new TermView.Row().add("No messages.", DIM).noPress());
        boolean outgoing = folder.equals(WlMailbox.OUTBOX) || folder.equals(WlMailbox.SENT);
        for (final WlMailbox.Entry e : list) {
            String who = outgoing ? "to " + (e.to.isEmpty() ? "?" : e.to.get(0) + (e.to.size() > 1 ? " +" + (e.to.size() - 1) : ""))
                    : e.from;
            TermView.Row r = new TermView.Row().add(e.read ? "  " : "● ", ALERT, true)
                    .add(pad(fit(who, 26), 27), e.read ? SEC0 : STN, !e.read)
                    .add(shortDate(e.date), DIM);
            r.tap = col -> go("wlmsg:" + folder + ":" + e.mid);
            r.pressTok = SEC0;
            c.add(r);
            TermView.Row s = new TermView.Row().add("  " + fit((e.attachments > 0 ? "◊ " : "") + e.subject, W - 2),
                    e.read ? DIM : SUB, false);
            s.tap = r.tap;
            s.pressTok = SEC0;
            c.add(s);
        }
        c.add(new TermView.Row().noPress());
        if (folder.equals(WlMailbox.INBOX)) {
            c.add(button("Archive [" + mb.count(WlMailbox.ARCHIVE) + "]", DIM, () -> go("wlbox:" + WlMailbox.ARCHIVE)));
            c.add(new TermView.Row().noPress());
        }
        frame(rows, c);
    }

    private void buildWlMessage(List<TermView.Row> rows, List<TermView.Img> imgs, String arg) {
        int colon = arg.indexOf(':');
        final String folder = arg.substring(0, colon), mid = arg.substring(colon + 1);
        final WlMailbox mb = wl().mailbox;
        final WlMessage m = mb.load(folder, mid);
        pageHeader(rows, imgs, "WINLINK MESSAGE", folderTitle(folder) + "  ·  " + mid);
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        if (m == null) {
            c.add(new TermView.Row().add("That message is gone.", DIM).noPress());
            frame(rows, c);
            return;
        }
        if (folder.equals(WlMailbox.INBOX)) mb.markRead(mid);
        kv(c, "FROM", WlMessage.display(m.from()), STN);
        for (String t : m.to()) kv(c, "TO", WlMessage.display(t), SEC0);
        for (String t : m.cc()) kv(c, "CC", WlMessage.display(t), SEC0);
        long d = m.date();
        if (d > 0) {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE MMM d yyyy, HH:mm", Locale.US);
            kv(c, "DATE", f.format(new java.util.Date(d)), DIM);
        }
        kv(c, "SUBJECT", m.subject(), HOT);
        c.add(new TermView.Row().add(rep('─', W), DIM).noPress());
        for (String line : m.bodyText().split("\n", -1)) {
            List<String> parts = wrap(line, W);
            if (parts.isEmpty()) c.add(new TermView.Row().noPress());
            for (String p : parts) c.add(new TermView.Row().add(p, SEC0, false).noPress());
        }
        c.add(new TermView.Row().add(rep('─', W), DIM).noPress());
        for (final WlMessage.Attachment a : m.files) {
            String size = a.data.length < 2048 ? a.data.length + " B" : (a.data.length + 512) / 1024 + " KB";
            c.add(button("Save " + fit(a.name, W - 16) + " (" + size + ")", SEC0,
                    () -> saveToDownloads(a.name, guessMime(a.name), a.data)));
        }
        c.add(new TermView.Row().noPress());
        final String from = WlMessage.display(m.from());
        switch (folder) {
            case WlMailbox.INBOX:
            case WlMailbox.ARCHIVE:
                c.add(button("Reply", HOT, () -> composeWinlink(from, null, re(m.subject()), quote(m))));
                List<String> all = new ArrayList<>();
                all.add(from);
                for (String t : m.to()) if (!WlMessage.display(t).equalsIgnoreCase(wlCall())) all.add(WlMessage.display(t));
                for (String t : m.cc()) if (!WlMessage.display(t).equalsIgnoreCase(wlCall())) all.add(WlMessage.display(t));
                if (all.size() > 1) {
                    c.add(button("Reply all", SEC0, () -> composeWinlink(all.get(0),
                            String.join(", ", all.subList(1, all.size())), re(m.subject()), quote(m))));
                }
                c.add(button("Forward", SEC0, () -> {
                    nextComposeFiles = new ArrayList<>(m.files);
                    composeWinlink("", null, "Fw: " + m.subject(), quote(m));
                }));
                if (folder.equals(WlMailbox.INBOX)) {
                    c.add(button("Archive", SEC0, () -> {
                        mb.move(WlMailbox.INBOX, WlMailbox.ARCHIVE, mid);
                        showMessage("Archived", HOT);
                        onBackPressed();
                    }));
                }
                break;
            case WlMailbox.OUTBOX:
                if (PacketMonitor.get().aprs.winlink.busy() && PacketMonitor.get().aprs.winlink.mid().equals(mid)) {
                    c.add(button("Going out by APRS: view", STN, () -> go("wlaprs")));
                    c.add(new TermView.Row().noPress());
                    frame(rows, c);
                    return;
                }
                c.add(button("Send by APRS", SEC0, () -> go("wlaprs:" + mid)));
                c.add(button("Edit", HOT, () -> {
                    List<String> cc = new ArrayList<>();
                    for (String t : m.cc()) cc.add(WlMessage.display(t));
                    List<String> to = new ArrayList<>();
                    for (String t : m.to()) to.add(WlMessage.display(t));
                    editingMid = mid;
                    nextComposeFiles = new ArrayList<>(m.files);
                    composeWinlink(String.join(", ", to), String.join(", ", cc), m.subject(), m.bodyText());
                }));
                break;
            default:
                c.add(button("Forward", SEC0, () -> {
                    nextComposeFiles = new ArrayList<>(m.files);
                    composeWinlink("", null, "Fw: " + m.subject(), quote(m));
                }));
                break;
        }
        c.add(button("Delete", ALERT, () -> confirm("Delete this message?", () -> {
            mb.delete(folder, mid);
            showMessage("Deleted", HOT);
            onBackPressed();
        })));
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private static String re(String s) {
        return s.regionMatches(true, 0, "Re:", 0, 3) ? s : "Re: " + s;
    }

    private static String quote(WlMessage m) {
        StringBuilder b = new StringBuilder("\n\n--- ").append(WlMessage.display(m.from())).append(" wrote ");
        if (m.date() > 0) {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            b.append(f.format(new java.util.Date(m.date())));
        }
        b.append(" ---\n");
        for (String l : m.bodyText().split("\n")) b.append("> ").append(l).append('\n');
        return b.toString();
    }

    private static String guessMime(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".txt")) return "text/plain";
        if (n.endsWith(".xml")) return "text/xml";
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html";
        return "application/octet-stream";
    }

    private void confirm(String q, Runnable yes) {
        new android.app.AlertDialog.Builder(this).setMessage(q)
                .setPositiveButton("Yes", (dlg, w) -> yes.run())
                .setNegativeButton("No", null).show();
    }

    // ---------------------------------------------------------------- Winlink email by APRS

    /** What's stopping mail by APRS right now, or null. */
    private String cantMailByAprs() {
        String no = cantSendAprs();
        if (no != null) return no;
        if (prefs.getString(KEY_WPASS, "").isEmpty()) return "Set your Winlink password first (WINLINK 8)";
        String a = aprsCall(), w = wlCall();
        int dash = a.indexOf('-');
        if (!(dash > 0 ? a.substring(0, dash) : a).equalsIgnoreCase(w)) {
            return "APRS mail only works for the account with your plain APRS call. Yours are " + a + " and " + w;
        }
        return null;
    }

    private void text(List<TermView.Row> c, String s, int tok) {
        for (String l : wrap(s, W)) c.add(new TermView.Row().add(l, tok, false).noPress());
    }

    /** WINLINK > Email by APRS. */
    private void buildAprsMail(List<TermView.Row> rows, List<TermView.Img> imgs) {
        final AprsLink l = PacketMonitor.get().aprs.winlink;
        pageHeader(rows, imgs, "EMAIL BY APRS", "Winlink through " + AprsLink.GATEWAY);
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        final String pass = prefs.getString(KEY_WPASS, "");
        if (l.busy()) {
            c.add(new TermView.Row().add(fit(l.progress(), W), HOT, true).noPress());
            if (l.job() == AprsLink.Job.SEND) {
                WlMessage m = wl().mailbox.load(WlMailbox.OUTBOX, l.mid());
                if (m != null) kv(c, "SUBJECT", m.subject(), SEC0);
            }
            String paused = cantSendAprs();
            if (paused != null) text(c, "! On hold: " + paused, ALERT);
            c.add(new TermView.Row().noPress());
            c.add(button("Stop", ALERT, l::stop));
        } else {
            if (!l.note().isEmpty()) {
                text(c, l.note(), l.state() == AprsLink.State.DONE ? HOT : ALERT);
                c.add(new TermView.Row().noPress());
            }
            c.add(button("New message", HOT, () -> {
                composeForAprs = true;
                composeWinlink(null, null, null, null);
            }));
            c.add(button("Check my mail (sends: L)", HOT, () -> mailJob(() -> l.list(pass))));
        }
        if (PacketMonitor.get().aprs.messenger.messages(AprsLink.GATEWAY).size() > 0) {
            c.add(button("Every packet so far", SEC0, () -> go("chat:" + AprsLink.GATEWAY)));
        }
        c.add(new TermView.Row().noPress());

        List<AprsLink.Waiting> ws = l.waiting();
        if (!ws.isEmpty() || !l.listNote().isEmpty()) {
            c.add(new TermView.Row().add("WAITING AT WINLINK", DIM, true).noPress());
            if (ws.isEmpty()) text(c, l.listNote(), SEC0);
            for (final AprsLink.Waiting w : ws) {
                c.add(button("Read " + w.number + " (sends: R" + w.number + ")", SEC0, () -> mailJob(() -> l.read(w.number, pass))));
                for (String s : wrap(w.text, W - 4)) c.add(new TermView.Row().add("    " + s, STN, false).noPress());
            }
            c.add(new TermView.Row().noPress());
        }
        List<String> r = l.reading();
        if (!r.isEmpty()) {
            c.add(new TermView.Row().add("MESSAGE " + l.readingNumber(), DIM, true).noPress());
            text(c, String.join(" ", r), STN);
            text(c, "It's still in your Winlink mailbox. A normal Winlink session will bring it to your Inbox.", DIM);
            c.add(new TermView.Row().noPress());
        }

        if (!l.busy()) {
            List<WlMailbox.Entry> out = wl().mailbox.list(WlMailbox.OUTBOX);
            c.add(new TermView.Row().add("FROM YOUR OUTBOX", DIM, true).noPress());
            if (out.isEmpty()) text(c, "Nothing in it.", DIM);
            for (final WlMailbox.Entry e : out) {
                TermView.Row x = new TermView.Row().add(" ► ", HOT).add(fit(e.to.isEmpty() ? "?" : e.to.get(0), W - 3), STN);
                TermView.Row y = new TermView.Row().add("   " + fit((e.attachments > 0 ? "◊ " : "") + e.subject, W - 3), SUB, false);
                x.tap = col -> go("wlaprs:" + e.mid);
                y.tap = x.tap;
                x.pressTok = SEC0;
                y.pressTok = SEC0;
                c.add(x);
                c.add(y);
            }
            c.add(new TermView.Row().noPress());
        }
        if (PacketMonitor.get().aprs.lastBeaconAgo() < 0) {
            text(c, "! Winlink only answers stations it has heard a position beacon from. You haven't sent one since PocketPacket started.", ALERT);
            c.add(button("Beacon now", SEC0, this::beaconNow));
            c.add(new TermView.Row().noPress());
        }
        aprsMailWarning(c);
        frame(rows, c);
    }

    private void aprsMailWarning(List<TermView.Row> c) {
        text(c, "! This is public. Anyone can read the addresses and the whole message, on the radio and on APRS websites.", ALERT);
        text(c, "It needs an APRS igate in range, and igates that pass replies back to RF. In some areas they don't, and then it "
                + "won't work even if you're heard.", DIM);
        text(c, "Your password is never sent. Winlink asks for three of its characters, a different three each time, and they go out "
                + "mixed with three made-up ones. Someone who listens to many logins could work out parts of it, so don't use that "
                + "password anywhere else.", DIM);
        c.add(new TermView.Row().noPress());
    }

    private interface MailJob {
        String start();
    }

    private void mailJob(MailJob j) {
        String no = cantMailByAprs();
        if (no == null) no = j.start();
        if (no != null) showMessage(no, ALERT);
        render(false);
    }

    /** One Outbox message: the packets it becomes, and the button to send them. */
    private void buildAprsMailSend(List<TermView.Row> rows, List<TermView.Img> imgs, final String mid) {
        final AprsLink l = PacketMonitor.get().aprs.winlink;
        pageHeader(rows, imgs, "SEND BY APRS", "Nothing goes until you tap Send");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        WlMessage m = wl().mailbox.load(WlMailbox.OUTBOX, mid);
        if (m == null) {
            text(c, "That message isn't in the Outbox any more.", DIM);
            c.add(new TermView.Row().noPress());
            frame(rows, c);
            return;
        }
        final AprsLink.Plan p = AprsLink.plan(m);
        if (!p.problems.isEmpty()) {
            c.add(new TermView.Row().add("THIS ONE CAN'T GO BY APRS", ALERT, true).noPress());
            for (String s : p.problems) text(c, "- " + s, ALERT);
            text(c, "It's still in your Outbox. Change it there, or send it with a normal Winlink session.", SEC0);
            c.add(new TermView.Row().noPress());
            c.add(button("Open it in the Outbox", HOT, () -> go("wlmsg:" + WlMailbox.OUTBOX + ":" + mid)));
            c.add(new TermView.Row().noPress());
            frame(rows, c);
            return;
        }
        int n = p.packets.size();
        c.add(new TermView.Row().add("THIS GOES OUT ON THE AIR, TO " + AprsLink.GATEWAY, DIM, true).noPress());
        for (int i = 0; i < n; i++) {
            List<String> w = wrap(p.packets.get(i), W - 4);
            for (int k = 0; k < w.size(); k++) {
                c.add(new TermView.Row().add(k == 0 ? pad((i + 1) + ".", 4) : "    ", DIM).add(w.get(k), HOT, false).noPress());
            }
        }
        c.add(new TermView.Row().noPress());
        kv(c, "PACKETS", n + ", or " + (n + 2) + " with a login", HOT);
        text(c, "A login adds two: six characters to answer Winlink's question, then packet 1 again. Your phone also acks each reply, "
                + "and repeats a packet that gets no ack.", DIM);
        if (p.changed) text(c, "Some characters were changed: APRS only carries plain ones. Blank lines are left out.", ALERT);
        c.add(new TermView.Row().noPress());
        boolean again = l.state() == AprsLink.State.UNCONFIRMED && l.mid().equals(mid);
        if (again) text(c, "! You already sent this one and it was never confirmed. It may have gone, and would arrive twice.", ALERT);
        c.add(button(again ? "Send it again" : "Send it", HOT, () -> {
            String no = cantMailByAprs();
            if (no == null && wl().busy()) no = "A Winlink session is running. Wait for it to finish";
            if (no == null) no = l.send(p, mid, prefs.getString(KEY_WPASS, ""));
            if (no != null) {
                showMessage(no, ALERT);
                return;
            }
            if (!stack.isEmpty() && stack.peek().equals("wlaprs")) screen = stack.pop();
            else screen = "wlaprs";
            render(true);
        }));
        c.add(new TermView.Row().noPress());
        aprsMailWarning(c);
        frame(rows, c);
    }

    // ---------------------------------------------------------------- moving to a new phone

    private boolean backupMail;                      // include Winlink mail; off every time the app starts
    private boolean backupBusy;
    private HrlBackup restoring;                     // the file that's open, nothing changed yet
    private boolean restoreReplace;
    private final List<String> restoreNotes = new ArrayList<>();

    private int mailCount() {
        int n = 0;
        for (String f : WlMailbox.FOLDERS) n += wl().mailbox.count(f);
        return n;
    }

    private void buildBackup(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "MOVE TO A NEW PHONE", "One file with your setup in it");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        if (!restoreNotes.isEmpty()) {
            c.add(new TermView.Row().add("RESTORED", HOT, true).noPress());
            for (String s : restoreNotes) text(c, "- " + s, HOT);
            c.add(new TermView.Row().noPress());
        }
        c.add(new TermView.Row().add("ON THE OLD PHONE", DIM, true).noPress());
        text(c, "Saves your settings, theme, stations, routes and Winlink gateways.", SEC0);
        final int mail = mailCount();
        c.add(choice(backupMail, "Winlink mail too (" + mail + (mail == 1 ? " message)" : " messages)"), () -> {
            backupMail = !backupMail;
            render(false);
        }));
        c.add(button(backupBusy ? "Saving ..." : "Save to a file", HOT, this::pickBackup));
        List<String> typed = BackupKeys.typedInRoutes(prefs.getString(KEY_ROUTES, ""));
        if (!typed.isEmpty()) {
            c.add(new TermView.Row().noPress());
            text(c, "! Your routes type these at a node, and they go in the file. Take out any that's a password first (TERMINAL 3):", ALERT);
            for (String s : typed) c.add(new TermView.Row().add("  " + fit(s, W - 2), ALERT, false).noPress());
        }
        c.add(new TermView.Row().noPress());
        c.add(new TermView.Row().add("ON THE NEW PHONE", DIM, true).noPress());
        text(c, "Get the file onto it, then open it here. You see what's in it before anything changes.", SEC0);
        c.add(button("Open a backup file", HOT, () -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startPicker(i, REQ_RESTORE);
        }));
        c.add(new TermView.Row().noPress());
        text(c, "Left out, so set them again on the new phone: your Winlink password (WINLINK 8) and your Bluetooth radio (RADIO 9). "
                + "Session logs, APRS messages and what you typed in the terminal stay behind too.", ALERT);
        text(c, "The file isn't locked. It has your call sign, any fixed position you set" + (backupMail ? ", your mail" : "")
                + " and your station notes in it, so don't post it anywhere public.", DIM);
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void startPicker(Intent i, int req) {
        try {
            startActivityForResult(i, req);
        } catch (android.content.ActivityNotFoundException e) {
            showMessage("This phone has no file picker", ALERT);
        }
    }

    private void pickBackup() {
        if (backupBusy) return;
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        startPicker(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE, "PocketPacket-backup-" + day + ".zip"), REQ_BACKUP);
    }

    private void writeBackup(final Uri uri) {
        if (backupBusy) return;
        backupBusy = true;
        final boolean mail = backupMail;
        final HrlBackup b = new HrlBackup();
        b.app = BackupKeys.APP;
        b.appVersion = versionName();
        b.made = System.currentTimeMillis();
        BackupKeys.collect(prefs.getAll(), b);
        render(false);
        new Thread(() -> {
            String err = null;
            int n = 0;
            try {
                if (mail) {
                    WlMailbox mb = wl().mailbox;
                    StringBuilder read = new StringBuilder();
                    for (String f : WlMailbox.FOLDERS) {
                        for (WlMailbox.Entry e : mb.list(f)) {
                            String path = "winlink/" + f + "/" + e.mid + ".b2f";
                            WlMessage m = mb.load(f, e.mid);
                            if (m == null || !BackupKeys.mail(path)) continue;
                            b.files.put(path, m.toBytes());
                            if (e.read) read.append(e.mid).append('\n');
                            n++;
                        }
                    }
                    b.files.put(BackupKeys.READ_LIST, read.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                try (java.io.OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("couldn't open the file");
                    b.write(out);
                }
                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {     // make sure it can be read back
                    if (in == null || !HrlBackup.read(in).settings.equals(b.settings)) throw new IOException("it didn't save properly");
                }
            } catch (Exception e) {
                err = e.getMessage() == null ? "couldn't write the file" : e.getMessage();
            }
            final String ferr = err;
            final int count = n;
            runOnUiThread(() -> {
                backupBusy = false;
                if (isFinishing() || isDestroyed()) return;
                if (ferr != null) showMessage("Not saved: " + ferr, ALERT);
                else showMessage("Saved " + b.settings.size() + " settings" + (mail ? " and " + count + " mail messages" : ", no mail"), HOT);
                render(false);
            });
        }, "backup").start();
    }

    private void openBackup(final Uri uri) {
        new Thread(() -> {
            HrlBackup b = null;
            String err = null;
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("couldn't open it");
                b = HrlBackup.read(in);
                if (!b.app.equals(BackupKeys.APP)) throw new IOException("it's a backup from " + b.app + ". Open it in that app");
            } catch (Exception e) {
                err = e.getMessage() == null ? "couldn't read it" : e.getMessage();
            }
            final HrlBackup fb = b;
            final String ferr = err;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (ferr != null) {
                    showMessage("Can't use that file: " + ferr, ALERT);
                    return;
                }
                restoring = fb;
                restoreReplace = false;
                restoreNotes.clear();
                if (!screen.equals("restore")) go("restore");
                else render(true);
            });
        }, "restore").start();
    }

    private static String words(Object v) {
        return v == null || v.toString().isEmpty() ? "none" : v.toString();
    }

    private void buildRestore(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "RESTORE", "Nothing has changed yet");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        final HrlBackup b = restoring;
        if (b == null) {
            text(c, "Open a backup file first.", DIM);
            frame(rows, c);
            return;
        }
        java.util.Map<String, ?> now = prefs.getAll();
        final List<String> mail = new ArrayList<>();
        for (String p : b.files.keySet()) if (BackupKeys.mail(p)) mail.add(p);
        c.add(new TermView.Row().add("IN THE FILE", DIM, true).noPress());
        kv(c, "MADE", new SimpleDateFormat("MMM d, yyyy, h:mm a", Locale.US).format(new Date(b.made)), SEC0);
        kv(c, "BY", b.app + " " + b.appVersion, SEC0);
        c.add(new TermView.Row().noPress());
        c.add(new TermView.Row().add(pad("", 12) + pad("IN FILE", 14) + "THIS PHONE", DIM, true).noPress());
        both(c, "Call sign", words(b.settings.get(KEY_CALL)), words(now.get(KEY_CALL)));
        both(c, "APRS call", words(b.settings.get(KEY_ACALL)), words(now.get(KEY_ACALL)));
        both(c, "Theme", b.settings.get(KEY_THEME) == null ? "default" : words(b.settings.get(KEY_THEME)), theme.name);
        both(c, "Stations", "" + BackupKeys.count(b.settings.get(KEY_STATIONS)), "" + BackupKeys.count(now.get(KEY_STATIONS)));
        both(c, "Routes", "" + BackupKeys.count(b.settings.get(KEY_ROUTES)), "" + BackupKeys.count(now.get(KEY_ROUTES)));
        both(c, "Gateways", "" + BackupKeys.count(b.settings.get(KEY_WGATES)), "" + BackupKeys.count(now.get(KEY_WGATES)));
        both(c, "Mail", "" + mail.size(), "" + mailCount());
        c.add(new TermView.Row().noPress());
        final java.util.Map<String, Object> ch = BackupKeys.changes(b, now, restoreReplace);
        c.add(choice(!restoreReplace, "Only add what's missing here", () -> {
            restoreReplace = false;
            render(false);
        }));
        c.add(choice(restoreReplace, "Replace mine with the file's", () -> {
            restoreReplace = true;
            render(false);
        }));
        int over = 0;
        for (String k : ch.keySet()) if (now.get(k) != null && !"".equals(now.get(k))) over++;
        text(c, ch.size() + (ch.size() == 1 ? " setting changes" : " settings change") + (restoreReplace && over > 0 ? ", and " + over
                + " of yours " + (over == 1 ? "is" : "are") + " replaced, lists included." : ".")
                + " Mail is only ever added.", restoreReplace && over > 0 ? ALERT : SEC0);
        c.add(new TermView.Row().noPress());
        final int replaced = restoreReplace ? over : 0;
        c.add(button("Restore", HOT, () -> {
            if (PacketMonitor.get().isRunning()) {
                showMessage("Stop the monitor first (MONITOR 1)", ALERT);
                return;
            }
            if (wl().busy()) {
                showMessage("A Winlink session is running. Wait for it to finish", ALERT);
                return;
            }
            if (replaced > 0) confirm("Replace " + replaced + " of this phone's settings with the file's? This can't be undone.", () -> restore(b, ch, mail));
            else restore(b, ch, mail);
        }));
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private static void both(List<TermView.Row> c, String name, String file, String here) {
        c.add(new TermView.Row().add(pad(name, 12), SUB).add(pad(fit(file, 13), 14), HOT, false).add(fit(here, W - 26), SEC0, false).noPress());
    }

    private void restore(HrlBackup b, java.util.Map<String, Object> ch, List<String> mail) {
        SharedPreferences.Editor e = prefs.edit();
        for (java.util.Map.Entry<String, Object> x : ch.entrySet()) {
            Object v = x.getValue();
            if (v instanceof String) e.putString(x.getKey(), (String) v);
            else if (v instanceof Boolean) e.putBoolean(x.getKey(), (Boolean) v);
            else if (v instanceof Integer) e.putInt(x.getKey(), (Integer) v);
            else if (v instanceof Long) e.putLong(x.getKey(), (Long) v);
        }
        restoreNotes.clear();
        if (!e.commit()) {
            showMessage("Couldn't save the settings on this phone", ALERT);
            return;
        }
        int added = 0, had = 0, bad = 0;
        WlMailbox mb = wl().mailbox;
        for (String p : mail) {
            String[] s = p.split("/");
            String mid = s[2].substring(0, s[2].length() - 4);
            if (mb.haveInbound(mid) || mb.load(WlMailbox.OUTBOX, mid) != null) {
                had++;
                continue;
            }
            try {
                byte[] raw = b.files.get(p);
                WlMessage.parse(raw);
                mb.save(s[1], raw, mid);
                added++;
            } catch (IOException | RuntimeException x) {
                bad++;
            }
        }
        byte[] read = b.files.get(BackupKeys.READ_LIST);
        if (read != null) {
            for (String m : new String(read, java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                if (m.matches("[A-Za-z0-9_]{1,40}")) mb.markRead(m);
            }
        }
        theme = HrlTheme.byName(prefs.getString(KEY_THEME, HrlTheme.DEFAULT));
        crt = prefs.getBoolean(KEY_CRT, false);
        applyRadioSettings();
        applyAprsSettings();
        restoring = null;
        restoreNotes.add(ch.size() + (ch.size() == 1 ? " setting" : " settings"));
        if (!mail.isEmpty()) {
            restoreNotes.add(added + " mail messages" + (had > 0 ? ", " + had + " already here" : "") + (bad > 0 ? ", " + bad + " couldn't be read" : ""));
        }
        if (prefs.getString(KEY_WPASS, "").isEmpty()) restoreNotes.add("Now enter your Winlink password again: WINLINK 8");
        if (btLink() && prefs.getString(KEY_BTADDR, "").isEmpty()) restoreNotes.add("And pick your Bluetooth radio again: RADIO 9");
        if (!stack.isEmpty() && stack.peek().equals("backup")) screen = stack.pop();
        else screen = "backup";
        render(true);
        showMessage("Restored", HOT);
    }

    // ---------------------------------------------------------------- compose

    private String editingMid;     // outbox message being edited (replaced on save)
    private boolean composeForAprs;    // on to "send by APRS" once it's in the outbox

    // attachments for the message being written
    static final String KEY_WL_PHOTO = "wlPhotoSize";   // 0 small, 1 medium, 2 large
    private static final int[] PHOTO_PX = {640, 1024, 1600};
    private static final int[] PHOTO_Q = {55, 65, 75};
    private static final String[] PHOTO_NAME = {"Small", "Medium", "Large"};
    /** Winlink's usual limit for a whole message; bigger ones may be refused. */
    private static final int WL_SIZE_WARN = 120 * 1024;
    private static final int FILE_MAX = 2 * 1024 * 1024;
    private final List<WlMessage.Attachment> composeFiles = new ArrayList<>();
    private List<WlMessage.Attachment> nextComposeFiles = null;    // carried into the next compose (edit, forward)
    private Runnable composeRefresh = null;                         // redraws the compose window's buttons
    private boolean attachBusy = false;

    private void composeWinlink(String toInit, String ccInit, String subjInit, String bodyInit) {
        composeFiles.clear();
        if (nextComposeFiles != null) composeFiles.addAll(nextComposeFiles);
        nextComposeFiles = null;
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.BLACK);
        box.setPadding(dp(8), dp(8), dp(8), dp(8));
        TermView top = new TermView(this, regular, bold);
        List<TermView.Row> tr = new ArrayList<>();
        String title = "WINLINK MESSAGE  ·  from " + wlCall();
        tr.add(new TermView.Row().add("╭─ " + fit(title, COLS - 6) + " " + rep('─', Math.max(0, COLS - fit(title, COLS - 6).length() - 5)) + "╮", SEC0));
        for (String w : wrap("To: call signs or email addresses, separated by commas. It waits in the "
                + "outbox until the next send/receive. Keep it short: 1200 baud is about 100 bytes a second.", COLS - 4)) {
            tr.add(new TermView.Row().add("│ ", SEC0).add(pad(w, COLS - 4), SEC0, false).add(" │", SEC0));
        }
        tr.add(new TermView.Row().add("╰" + rep('─', COLS - 2) + "╯", SEC0));
        top.setTheme(theme, false);
        top.setContent(tr, null);
        box.addView(top);
        LinearLayout.LayoutParams full = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        full.setMargins(dp(4), dp(6), dp(4), dp(2));
        final EditText to = field("To", toInit == null ? "" : toInit, false, false, 0);
        to.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        to.setTypeface(bold);
        final EditText cc = field("Cc (optional)", ccInit == null ? "" : ccInit, false, false, 0);
        cc.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        cc.setTypeface(bold);
        final EditText subj = field("Subject", subjInit == null ? "" : subjInit, false, false, 120);
        subj.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        subj.setTypeface(bold);
        final EditText body = field("Message", bodyInit == null ? "" : bodyInit, true, false, 0);
        box.addView(to, full);
        box.addView(cc, full);
        box.addView(subj, full);
        box.addView(body, full);

        final TermView buttons = new TermView(this, regular, bold);
        final List<TermView.Row> br = new ArrayList<>();
        TermView.Row save = new TermView.Row().add(" ► ", HOT).add("[ PUT IN OUTBOX ]", HOT);
        save.tap = c -> {
            List<String> tos = splitAddresses(to.getText().toString());
            List<String> ccs = splitAddresses(cc.getText().toString());
            String bad = firstBadAddress(tos, ccs);
            if (tos.isEmpty()) {
                showMessage("Put at least one call sign or email in To", ALERT);
                return;
            }
            if (bad != null) {
                showMessage("\"" + bad + "\" isn't a call sign or an email address", ALERT);
                return;
            }
            String sj = subj.getText().toString().trim();
            if (sj.isEmpty()) {
                showMessage("Add a subject", ALERT);
                return;
            }
            String bd = body.getText().toString();
            if (bd.trim().isEmpty() && composeFiles.isEmpty()) {
                showMessage("The message is empty", ALERT);
                return;
            }
            if (attachBusy) {
                showMessage("Still getting the attachment ready", ALERT);
                return;
            }
            String me = wlCall();
            if (me.isEmpty()) {
                showMessage("Set your Winlink call first (WINLINK 8)", ALERT);
                return;
            }
            WlMessage m = WlMessage.create(me, tos, ccs, sj, bd, System.currentTimeMillis());
            for (WlMessage.Attachment a : composeFiles) m.addFile(a.name, a.data);
            try {
                wl().mailbox.save(WlMailbox.OUTBOX, m);
                if (editingMid != null) wl().mailbox.delete(WlMailbox.OUTBOX, editingMid);
            } catch (java.io.IOException e) {
                showMessage("Couldn't save: " + e.getMessage(), ALERT);
                return;
            }
            boolean byAprs = composeForAprs;
            composeForAprs = false;
            editingMid = null;
            composeRefresh = null;
            composeFiles.clear();
            d.dismiss();
            if (byAprs) {
                go("wlaprs:" + m.mid());
                return;
            }
            int size = Lzhuf.compress(m.toBytes()).length;
            showMessage("In the outbox (" + size + " bytes compressed, about " + Math.max(1, size / 80)
                    + " s on the air)", HOT);
            render(false);
        };
        TermView.Row cancel = new TermView.Row().add(" ► ", HOT).add("[ CANCEL ]", DIM);
        cancel.tap = c -> {
            composeForAprs = false;
            editingMid = null;
            composeRefresh = null;
            composeFiles.clear();
            d.dismiss();
        };
        composeRefresh = () -> {
            br.clear();
            addAttachmentRows(br);
            br.add(new TermView.Row().noPress());
            br.add(save);
            br.add(cancel);
            buttons.setTheme(theme, false);
            buttons.setContent(br, null);
        };
        composeRefresh.run();
        box.addView(buttons);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        d.setContentView(sv);
        d.setOnCancelListener(x -> {
            composeForAprs = false;
            editingMid = null;
            composeRefresh = null;
            composeFiles.clear();
        });
        Window win = d.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
        if (to.getText().length() == 0) to.requestFocus();
        else if (subj.getText().length() == 0) subj.requestFocus();
        else {
            body.requestFocus();
            body.setSelection(0);
        }
    }

    /** The compose window's attachment list, size and airtime, and the attach buttons. */
    private void addAttachmentRows(List<TermView.Row> br) {
        int total = 0;
        for (WlMessage.Attachment a : composeFiles) total += a.data.length;
        if (!composeFiles.isEmpty()) {
            br.add(new TermView.Row().noPress());
            for (final WlMessage.Attachment a : new ArrayList<>(composeFiles)) {
                TermView.Row r = new TermView.Row().add(" ◊ ", HOT)
                        .add(pad(fit(a.name, COLS - 22), COLS - 21), SEC0, false)
                        .add(pad(sizeText(a.data.length), 7), SUB).add("[ X ]", DIM);
                r.tap = c -> {
                    composeFiles.remove(a);
                    if (composeRefresh != null) composeRefresh.run();
                    showMessage("Removed " + a.name, DIM);
                };
                r.pressTok = SEC0;
                br.add(r);
            }
            int secs = Math.max(1, total / 80);
            String air = secs < 90 ? secs + " s" : (secs + 30) / 60 + " min";
            br.add(new TermView.Row().add("   " + composeFiles.size() + " attached · " + sizeText(total)
                    + " · about " + air + " by radio", total > WL_SIZE_WARN ? ALERT : DIM, false).noPress());
            if (total > WL_SIZE_WARN) {
                br.add(new TermView.Row().add("   Over 120 KB: Winlink may refuse it", ALERT, false).noPress());
            }
        }
        br.add(new TermView.Row().noPress());
        if (attachBusy) {
            br.add(new TermView.Row().add("   Getting the attachment ready ...", HOT).noPress());
        } else {
            TermView.Row ph = new TermView.Row().add(" ► ", HOT).add("[ ATTACH PHOTO ]", HOT);
            ph.tap = c -> pickAttachment(true);
            br.add(ph);
        }
        final int ps = Math.max(0, Math.min(2, prefs.getInt(KEY_WL_PHOTO, 0)));
        TermView.Row sz = new TermView.Row().add("   Photo size  ", SEC0, false)
                .add("◄ " + PHOTO_NAME[ps] + " (" + PHOTO_PX[ps] + " px) ►", HOT);
        sz.tap = c -> {
            prefs.edit().putInt(KEY_WL_PHOTO, (ps + 1) % PHOTO_PX.length).apply();
            if (composeRefresh != null) composeRefresh.run();
        };
        sz.pressTok = SEC0;
        br.add(sz);
        if (!attachBusy) {
            TermView.Row fl = new TermView.Row().add(" ► ", HOT).add("[ ATTACH FILE ]", SEC0);
            fl.tap = c -> pickAttachment(false);
            br.add(fl);
        }
    }

    private static String sizeText(int n) {
        return n < 1024 ? n + " B" : (n + 512) / 1024 + " KB";
    }

    private void pickAttachment(boolean photo) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(photo ? "image/*" : "*/*");
        try {
            startActivityForResult(Intent.createChooser(i, photo ? "Attach a photo" : "Attach a file"),
                    photo ? REQ_WL_PHOTO : REQ_WL_FILE);
        } catch (Exception e) {
            showMessage("No app on this phone can pick files", ALERT);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_BACKUP || requestCode == REQ_RESTORE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                if (requestCode == REQ_BACKUP) writeBackup(data.getData());
                else openBackup(data.getData());
            }
            return;
        }
        if (requestCode != REQ_WL_PHOTO && requestCode != REQ_WL_FILE) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        final boolean photo = requestCode == REQ_WL_PHOTO;
        final int ps = Math.max(0, Math.min(2, prefs.getInt(KEY_WL_PHOTO, 0)));
        attachBusy = true;
        if (composeRefresh != null) composeRefresh.run();
        new Thread(() -> {
            WlMessage.Attachment a = null;
            String err = null;
            try {
                String name = displayName(uri);
                if (photo) a = shrinkPhoto(uri, name, PHOTO_PX[ps], PHOTO_Q[ps]);
                else a = new WlMessage.Attachment(name, readAll(uri, FILE_MAX));
            } catch (Exception e) {
                err = e.getMessage() == null ? "couldn't read it" : e.getMessage();
            }
            final WlMessage.Attachment fa = a;
            final String ferr = err;
            runOnUiThread(() -> {
                attachBusy = false;
                if (fa != null && composeRefresh != null) {
                    composeFiles.add(fa);
                    showMessage("Attached " + fa.name + " (" + sizeText(fa.data.length) + ")", HOT);
                } else if (ferr != null) {
                    showMessage("Couldn't attach: " + ferr, ALERT);
                }
                if (composeRefresh != null) composeRefresh.run();
            });
        }, "wl-attach").start();
    }

    private String displayName(Uri uri) {
        String name = null;
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
        } catch (RuntimeException ignored) {
            // fall back below
        }
        if (name == null || name.trim().isEmpty()) {
            String last = uri.getLastPathSegment();
            name = last == null ? "attachment" : last;
        }
        return name;
    }

    private byte[] readAll(Uri uri, int max) throws java.io.IOException {
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new java.io.IOException("couldn't open it");
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > max) throw new java.io.IOException("it's over " + (max / 1024 / 1024) + " MB, too big for Winlink");
            }
            return out.toByteArray();
        }
    }

    /** A photo made small enough for radio: longest side maxPx, upright (EXIF), JPEG at quality q. */
    private WlMessage.Attachment shrinkPhoto(Uri uri, String name, int maxPx, int q) throws java.io.IOException {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            android.graphics.BitmapFactory.decodeStream(in, null, o);
        }
        if (o.outWidth <= 0 || o.outHeight <= 0) throw new java.io.IOException("that isn't a picture this phone can read");
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2;
        android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
        o2.inSampleSize = sample;
        android.graphics.Bitmap bm;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            bm = android.graphics.BitmapFactory.decodeStream(in, null, o2);
        }
        if (bm == null) throw new java.io.IOException("that isn't a picture this phone can read");
        int rot = 0;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            if (in != null) {
                int or = new android.media.ExifInterface(in).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                        android.media.ExifInterface.ORIENTATION_NORMAL);
                rot = or == android.media.ExifInterface.ORIENTATION_ROTATE_90 ? 90
                        : or == android.media.ExifInterface.ORIENTATION_ROTATE_180 ? 180
                        : or == android.media.ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            }
        } catch (Exception ignored) {
            // no EXIF: leave it as it is
        }
        float scale = Math.min(1f, (float) maxPx / Math.max(bm.getWidth(), bm.getHeight()));
        android.graphics.Matrix mx = new android.graphics.Matrix();
        mx.postScale(scale, scale);
        if (rot != 0) mx.postRotate(rot);
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), mx, true);
        java.io.ByteArrayOutputStream jpg = new java.io.ByteArrayOutputStream();
        out.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, jpg);
        if (out != bm) out.recycle();
        bm.recycle();
        String base = name;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        return new WlMessage.Attachment(base + ".jpg", jpg.toByteArray());
    }

    static List<String> splitAddresses(String s) {
        List<String> out = new ArrayList<>();
        for (String p : s.split("[,;\\s]+")) if (!p.trim().isEmpty()) out.add(p.trim());
        return out;
    }

    private static String firstBadAddress(List<String> a, List<String> b) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b);
        for (String x : all) {
            if (x.matches("(?i)[A-Z0-9]{1,6}(-[0-9]{1,2})?")) continue;
            if (x.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) continue;
            return x;
        }
        return null;
    }

    // ---------------------------------------------------------------- session log

    private void buildWlLog(List<TermView.Row> rows, List<TermView.Img> imgs) {
        WinlinkEngine e = wl();
        String st = e.busy() ? (e.state() == WinlinkEngine.State.CONNECTING ? "Calling " + e.peer()
                : e.state() == WinlinkEngine.State.CLOSING ? "Finishing up" : "Exchanging mail with " + e.peer())
                : (e.lastResult().isEmpty() ? "No session yet" : e.lastResult());
        pageHeader(rows, imgs, "WINLINK SESSION", st);
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        if (e.busy()) {
            c.add(button("Stop", ALERT, () -> {
                e.stop();
                render(false);
            }));
            if (e.overRadio()) {
                Ax25Link lk = PacketMonitor.get().link();
                int left = lk.queuedBytes();
                if (lk.isConnected() && (left > 0 || lk.unacked() > 0)) {
                    c.add(new TermView.Row().add("On the air: " + left + " bytes waiting, " + lk.unacked()
                            + " frames not yet acked" + (lk.retryCount() > 0 ? ", retry " + lk.retryCount() : ""), STN).noPress());
                }
            }
        } else {
            c.add(button("Send/receive by radio", HOT, this::winlinkRadio));
            c.add(button("Send/receive by internet", SEC0, this::winlinkInternet));
            WlMailbox mb = e.mailbox;
            if (mb.unread() > 0) c.add(button("Inbox: " + mb.unread() + " new", ALERT, () -> go("wlbox:" + WlMailbox.INBOX)));
        }
        c.add(new TermView.Row().noPress());
        java.text.SimpleDateFormat tf = new java.text.SimpleDateFormat("HH:mm:ss", Locale.US);
        List<WinlinkEngine.Line> lines = e.lines();
        int from = Math.max(0, lines.size() - 600);
        for (int i = from; i < lines.size(); i++) {
            WinlinkEngine.Line l = lines.get(i);
            int tok = l.kind == '>' ? STN : l.kind == '<' ? SUB : l.kind == '!' ? ALERT : HOT;
            String text = (l.kind == '>' ? "> " : l.kind == '<' ? "< " : "") + l.text;
            List<String> parts = wrap(text, W - 9);
            for (int j = 0; j < parts.size(); j++) {
                c.add(new TermView.Row().add(j == 0 ? tf.format(new java.util.Date(l.t)) + " " : spaces(9), DIM)
                        .add(parts.get(j), tok, l.kind == '*' || l.kind == '!').noPress());
            }
        }
        if (lines.isEmpty()) {
            for (String l : wrap("Nothing yet. Send/receive by radio calls your gateway on the packet frequency; "
                    + "by internet reaches the Winlink server over Wi-Fi or data.", W)) {
                c.add(new TermView.Row().add(l, DIM).noPress());
            }
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void saveToDownloads(String name, String mime, byte[] data) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS);
                Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new java.io.IOException("couldn't create the file");
                try (java.io.OutputStream o = getContentResolver().openOutputStream(uri)) {
                    if (o == null) throw new java.io.IOException("couldn't open the file");
                    o.write(data);
                }
                showMessage("Saved to Downloads/" + name, HOT);
            } else {
                java.io.File out = new java.io.File(getExternalFilesDir(null), name);
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(out)) {
                    o.write(data);
                }
                showMessage("Saved to " + out.getAbsolutePath(), HOT);
            }
        } catch (Exception e) {
            showMessage("Couldn't save: " + e.getMessage(), ALERT);
        }
    }

    // ================================================================ first-run setup

    static final String KEY_SETUP = "setupDone";

    /** A fresh install (no call sign, setup never finished) starts on the setup guide. */
    private boolean needsSetup() {
        return !prefs.getBoolean(KEY_SETUP, false) && prefs.getString(KEY_CALL, "").isEmpty();
    }

    private void setupStep(List<TermView.Row> c, int n, String what, String state, boolean ok, Runnable action) {
        TermView.Row r = new TermView.Row().add(" " + n + ". ", HOT, true).add(pad(what, 20), SEC0, true)
                .add(fit(state, W - 26), ok ? HOT : STN, false);
        r.tap = col -> action.run();
        r.pressTok = SEC0;
        c.add(r);
    }

    private void buildSetup(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "WELCOME", "Let's get PocketPacket on the air");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        for (String l : wrap("PocketPacket is a packet radio station on your phone: a 1200-baud modem, a "
                + "terminal for nodes and BBSes, APRS, and Winlink email. Tap each step to set it up. "
                + "You can change any of it later in CONFIG and RADIO.", W)) {
            c.add(new TermView.Row().add(l, SEC0, false).noPress());
        }
        c.add(new TermView.Row().noPress());
        c.add(new TermView.Row().add("WHAT YOU NEED", HOT, true).noPress());
        for (String l : new String[]{
                "- An amateur radio licence and call sign",
                "- A 2 m radio (a handheld is fine)",
                "- A DigiRig Mobile and cables between phone and radio,",
                "  or a radio/TNC with Bluetooth KISS",
                "- Radio: squelch 0, VOX off, on the packet frequency"}) {
            c.add(new TermView.Row().add(l, SUB, false).noPress());
        }
        c.add(new TermView.Row().noPress());
        c.add(new TermView.Row().add("SETUP", HOT, true).noPress());
        String call = prefs.getString(KEY_CALL, "");
        setupStep(c, 1, "Your call sign", call.isEmpty() ? "tap to set" : call + "  ✓", !call.isEmpty(), this::editCallsign);
        boolean bt = btLink();
        String btn = prefs.getString(KEY_BTNAME, "");
        setupStep(c, 2, "Radio link", bt ? "Bluetooth TNC" + (btn.isEmpty() ? " (pick one)" : ": " + btn) : "DigiRig (USB)",
                !bt || !btn.isEmpty(), () -> {
                    toggleLink();
                    render(false);
                });
        if (bt) setupStep(c, 3, "Bluetooth TNC", btn.isEmpty() ? "tap to pick" : btn + "  ✓", !btn.isEmpty(), () -> go("btpick"));
        else setupStep(c, 3, "PTT", rtsPtt() ? usbPttLabel() + "  ✓" : "radio VOX", rtsPtt(), () -> {
            togglePtt();
            render(false);
        });
        boolean mic = bt || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean notif = notificationsOn();
        setupStep(c, 4, "Permissions", mic && notif ? "allowed  ✓" : "tap to allow", mic && notif, () -> {
            List<String> need = new ArrayList<>();
            if (!bt && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.RECORD_AUDIO);
            }
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.POST_NOTIFICATIONS);
            }
            if (need.isEmpty()) fixNotifications();
            else requestPermissions(need.toArray(new String[0]), REQ_NOTIF);
        });
        boolean bat = batteryOk();
        setupStep(c, 5, "Battery", bat ? "unrestricted  ✓" : "tap to fix", bat, this::fixBattery);
        setupStep(c, 6, "Mode", aprsMode() ? "APRS (" + aprsMhz() + ")" : "Packet terminal", true, () -> {
            toggleMode();
            render(false);
        });
        c.add(new TermView.Row().noPress());
        for (String l : wrap("Step 5 keeps Android from pausing PocketPacket with the screen off. Allow USB "
                + "access when Android asks: that's how PocketPacket keys the radio.", W)) {
            c.add(new TermView.Row().add(l, DIM, false).noPress());
        }
        c.add(new TermView.Row().noPress());
        c.add(button("Done: go to the main menu", HOT, () -> {
            if (prefs.getString(KEY_CALL, "").isEmpty()) {
                showMessage("Set your call sign first (step 1)", ALERT);
                return;
            }
            prefs.edit().putBoolean(KEY_SETUP, true).apply();
            stack.clear();
            screen = "main";
            render(true);
        }));
        c.add(button("Move from another phone", SEC0, () -> go("backup")));
        c.add(button("Quick start guide", SEC0, () -> go("help:quick")));
        c.add(button("System check", SEC0, () -> go("check")));
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    // ================================================================ APRS mode

    static final String KEY_MODE = "mode";               // "packet" or "aprs"
    static final String KEY_ACALL = "aprsCall";
    static final String KEY_APATH = "aprsPath";
    static final String KEY_ASYM = "aprsSym";
    static final String KEY_ACOMMENT = "aprsComment";
    static final String KEY_ARATE = "aprsRate";          // off, smart, or minutes
    static final String KEY_AFIXED = "aprsFixed";        // "lat, lon" or blank for GPS
    static final String KEY_ATAK = "aprsTak";
    static final String KEY_AMSGID = "aprsMsgId";        // the number the next APRS message gets
    static final String DEFAULT_PATH = "WIDE1-1,WIDE2-1";
    static final String[] RATES = {"smart", "1", "2", "5", "10", "20", "30", "off"};

    /** The symbols most people want; the last entry lets you type any two characters. */
    static final String[][] SYMBOLS = {
            {"/[", "Person / handheld"}, {"/>", "Car"}, {"/k", "Truck"}, {"/v", "Van"}, {"/j", "Jeep"},
            {"/R", "RV"}, {"/<", "Motorcycle"}, {"/b", "Bicycle"}, {"/-", "House"}, {"/y", "House with yagi"},
            {"/;", "Campground / portable"}, {"/s", "Boat"}, {"/'", "Small aircraft"}, {"/e", "Horse"},
            {"/a", "Ambulance"}, {"/f", "Fire truck"}, {"\\a", "ARES / RACES"}, {"\\k", "SUV"},
            {"/n", "Node"}, {"/#", "Digipeater"}, {"/r", "Antenna / repeater"}, {"/l", "Laptop"},
    };

    private boolean aprsMode() {
        return "aprs".equals(prefs.getString(KEY_MODE, "packet"));
    }

    String aprsCall() {
        return RadioSetup.aprsCall(prefs);
    }

    private String aprsSym() {
        String s = prefs.getString(KEY_ASYM, "/[");
        return s.length() == 2 ? s : "/[";
    }

    private String aprsRate() {
        return prefs.getString(KEY_ARATE, "smart");
    }

    /** {lat, lon} or null. Accepts "34.0522, -118.2437" or "34.0522 -118.2437". */
    static double[] parseLatLon(String s) {
        if (s == null) return null;
        String[] p = s.trim().split("[,\\s]+");
        if (p.length != 2) return null;
        try {
            double lat = Double.parseDouble(p[0]), lon = Double.parseDouble(p[1]);
            if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return null;
            return new double[]{lat, lon};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void applyAprsSettings() {
        RadioSetup.applyAprs(this);
    }

    private boolean locationOk() {
        return AprsEngine.locationPermitted(this);
    }

    /** The MODE switch: PACKET ◄ [knob] ► APRS, three rows tall; tap any row to flip it. */
    private void addModeSwitch(List<TermView.Row> rows) {
        boolean aprsOn = aprsMode();
        int on = aprsOn ? LOGO1 : STN;                  // same colours as the header's mode badge
        final int track = 14, knob = 6;
        int left = (COLS - (6 + 4 + track + 2 + 4 + 4)) / 2;
        String pad = spaces(left + 6 + 4);
        rows.add(center("MODE  ·  tap to switch", DIM, false).noPress());
        TermView.Row top = new TermView.Row().add(pad, SEC0).add("╭" + rep('─', track) + "╮", on);
        TermView.Row mid = new TermView.Row().add(spaces(left), SEC0)
                .add("PACKET", aprsOn ? DIM : STN, true, false).add(spaces(4), SEC0).add("│", on);
        if (aprsOn) mid.add(rep('─', track - knob - 1) + " ", DIM, false).add(rep('█', knob), on);
        else mid.add(rep('█', knob), on).add(" " + rep('─', track - knob - 1), DIM, false);
        mid.add("│", on).add(spaces(4), SEC0).add("APRS", aprsOn ? LOGO1 : DIM, true, false);
        TermView.Row bot = new TermView.Row().add(pad, SEC0).add("╰" + rep('─', track) + "╯", on);
        for (TermView.Row r : new TermView.Row[]{top, mid, bot}) {
            r.tap = c -> toggleMode();
            r.pressTok = SEC0;
            rows.add(r);
        }
    }

    private void toggleMode() {
        toggleMode(true);
    }

    private void toggleMode(boolean remind) {
        boolean aprs = !aprsMode();
        RadioSetup.hold(this, false);          // the pop-up below does that job here
        prefs.edit().putString(KEY_MODE, aprs ? "aprs" : "packet").apply();
        applyAprsSettings();
        if (aprs && !locationOk() && parseLatLon(prefs.getString(KEY_AFIXED, "")) == null) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
        }
        // a running monitor picks up the new foreground type (GPS with the screen off)
        if (PacketMonitor.get().isRunning()) MonitorService.start(this);
        render(true);
        showMessage(aprs ? "APRS mode. Tune the radio to " + aprsMhz() : "Packet mode. Tune the radio to your node (145.050)", HOT);
        if (remind) frequencyReminder(aprs);
    }

    // ---------------------------------------------------------------- the APRS frequency where we are

    static final String KEY_AFREQ = "aprsFreq";          // picked by hand, in Hz; 0 = automatic
    static final String KEY_AFREQ_TOLD = "aprsFreqTold"; // the one the user was last told to tune to
    static final String KEY_COUNTRY = "lastCountry";     // the last country the mobile network gave
    private static final long COUNTRY_EVERY = 10_000;
    private String netCountry = "";                      // the mobile network's country right now, or ""
    private long netCountryAt = -COUNTRY_EVERY;

    /** The country of the mobile network the phone is on (the visited one when roaming). Needs no permission. */
    private String networkCountry() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - netCountryAt < COUNTRY_EVERY) return netCountry;
        netCountryAt = now;
        android.telephony.TelephonyManager tm = (android.telephony.TelephonyManager) getSystemService(TELEPHONY_SERVICE);
        String c = tm == null ? "" : tm.getNetworkCountryIso();
        netCountry = AprsRegions.isCountry(c) ? c.trim().toUpperCase(Locale.US) : "";
        if (!netCountry.isEmpty() && !netCountry.equals(prefs.getString(KEY_COUNTRY, ""))) {
            prefs.edit().putString(KEY_COUNTRY, netCountry).apply();
        }
        return netCountry;
    }

    /** The APRS frequency from the phone's position (the beacon's, or the gateway finder's under a day old), or 0. */
    private long positionHz() {
        android.location.Location l = here();
        if (l != null) return AprsRegions.forPosition(l.getLatitude(), l.getLongitude());
        double[] p = lastPosition();
        return p == null || System.currentTimeMillis() - p[2] > 86_400_000L ? 0 : AprsRegions.forPosition(p[0], p[1]);
    }

    /** With no network and no clear position: the last network's country, else the phone's own region setting. */
    private String fallbackCountry() {
        String c = prefs.getString(KEY_COUNTRY, "");
        if (c.isEmpty()) c = Locale.getDefault().getCountry();
        return AprsRegions.isCountry(c) ? c : "US";
    }

    private long autoAprsHz() {
        String c = networkCountry();
        if (!c.isEmpty()) return AprsRegions.forCountry(c);
        long hz = positionHz();
        return hz > 0 ? hz : AprsRegions.forCountry(fallbackCountry());
    }

    private long aprsHz() {
        long set = prefs.getLong(KEY_AFREQ, 0);
        return set > 0 ? set : autoAprsHz();
    }

    private String aprsMhz() {
        return GatewayList.mhz(aprsHz());
    }

    /** Where the frequency comes from: "Germany", "this area", "set by hand". */
    private String aprsWhere() {
        if (prefs.getLong(KEY_AFREQ, 0) > 0) return "set by hand";
        String c = networkCountry();
        if (c.isEmpty()) {
            if (positionHz() > 0) return "this area";
            c = fallbackCountry();
        }
        return new Locale("", c).getDisplayCountry(Locale.US);
    }

    /** In APRS mode, says so when the phone turns up somewhere with a different APRS frequency. */
    private void checkAprsRegion() {
        if (!aprsMode() || prefs.getLong(KEY_AFREQ, 0) > 0) return;
        if (networkCountry().isEmpty() && positionHz() == 0) return;         // only a guess: don't interrupt for it
        long hz = autoAprsHz(), told = prefs.getLong(KEY_AFREQ_TOLD, 0);
        if (hz == told) return;
        // nobody told yet (first run of this version): the app always said 144.390 before
        if (told == 0 && hz == AprsRegions.NORTH_AMERICA) prefs.edit().putLong(KEY_AFREQ_TOLD, hz).apply();
        else frequencyReminder(true);
    }

    private void buildAprsFreq(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "APRS FREQUENCY", "It's different around the world");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        final long set = prefs.getLong(KEY_AFREQ, 0);
        kv(c, "TUNE TO", aprsMhz() + " MHz", HOT);
        kv(c, "FOR", aprsWhere(), SEC0);
        c.add(new TermView.Row().noPress());
        c.add(freqChoice(set == 0, "Automatic (by country or position)", 0));
        boolean listed = set == 0;
        for (AprsRegions.Area a : AprsRegions.AREAS) {
            c.add(freqChoice(a.hz == set, GatewayList.mhz(a.hz) + " MHz", a.hz));
            for (String l : wrap(a.places, W - 4)) {
                TermView.Row r = new TermView.Row().add("    " + l, DIM, false);
                r.tap = col -> setAprsFreq(a.hz);
                r.pressTok = SEC0;
                c.add(r);
            }
            if (a.hz == set) listed = true;
        }
        if (!listed) c.add(freqChoice(true, GatewayList.mhz(set) + " MHz (typed in)", set));
        c.add(new TermView.Row().noPress());
        c.add(button("Type a frequency", SEC0, () -> textDialog("APRS FREQUENCY",
                "The 2 m frequency APRS uses where you are, in MHz. Blank goes back to automatic.",
                set > 0 ? GatewayList.mhz(set) : "", false, false, v -> {
                    long hz = v.isEmpty() ? 0 : GatewayList.parseMhz(v);
                    if (hz < 0) {
                        showMessage("Type it in MHz, like 144.800", ALERT);
                        return false;
                    }
                    setAprsFreq(hz);
                    return true;
                })));
        c.add(new TermView.Row().noPress());
        String cc = networkCountry();
        boolean guess = set == 0 && (cc.isEmpty() ? positionHz() == 0 : !AprsRegions.named(cc));
        for (String l : wrap((guess ? "This one is a best guess for where you are: check it with local hams. " : "")
                + "PocketPacket tells you the frequency; you set the radio. Check your country's band plan before "
                + "you transmit somewhere new.", W)) {
            c.add(new TermView.Row().add(l, guess ? ALERT : DIM, false).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private TermView.Row freqChoice(boolean on, String name, long hz) {
        TermView.Row r = new TermView.Row().add(on ? "[x] " : "[ ] ", on ? HOT : SEC0).add(name, on ? HOT : STN, on);
        r.tap = col -> setAprsFreq(hz);
        r.pressTok = SEC0;
        return r;
    }

    private void setAprsFreq(long hz) {
        prefs.edit().putLong(KEY_AFREQ, hz).apply();
        prefs.edit().putLong(KEY_AFREQ_TOLD, aprsHz()).apply();
        render(false);
        showMessage("APRS: tune the radio to " + aprsMhz() + " MHz", HOT);
    }

    /** A pop-up that's hard to miss: the radio has to be retuned after switching modes. */
    private void frequencyReminder(boolean aprs) {
        if (aprs) prefs.edit().putLong(KEY_AFREQ_TOLD, aprsHz()).apply();
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCanceledOnTouchOutside(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.BLACK);
        int p = dp(8);
        box.setPadding(p, p, p, p);

        final int inner = COLS - 4;
        List<TermView.Row> tr = new ArrayList<>();
        tr.add(new TermView.Row().add("╔" + rep('═', COLS - 2) + "╗", ALERT));
        List<TermView.Row> body = new ArrayList<>();
        body.add(new TermView.Row());
        body.add(boxCenter(" ▲ CHANGE THE RADIO FREQUENCY ▲ ", ALERT, true, inner));
        body.add(new TermView.Row());
        String badge = aprs ? " APRS MODE " : " PACKET MODE ";
        String lead = "You're now in ";
        int lpad = Math.max(0, (inner - lead.length() - badge.length()) / 2);
        body.add(new TermView.Row().add(spaces(lpad), SEC0).add(lead, SEC0)
                .add(badge, aprs ? LOGO1 : STN, true, true));
        body.add(new TermView.Row());
        body.add(boxCenter("Tune your radio to", SUB, false, inner));
        body.add(boxCenter(aprs ? " " + aprsMhz() + " MHz " : " YOUR NODE'S FREQUENCY ", HOT, true, inner));
        body.add(new TermView.Row());
        String why = aprs
                ? (prefs.getLong(KEY_AFREQ, 0) > 0 ? "That's the APRS frequency you picked." : "That's the APRS frequency for "
                  + aprsWhere() + ".") + " Beacons and messages go out on whatever "
                  + "the radio is tuned to."
                : "Most packet nodes are between 145.010 and 145.090 (145.050 is common). The terminal "
                  + "and Winlink use whatever the radio is tuned to.";
        for (String w : wrap(why, inner)) body.add(new TermView.Row().add(w, SEC0, false));
        body.add(new TermView.Row());
        for (TermView.Row c : body) {
            TermView.Row r = new TermView.Row().add("║ ", ALERT);
            r.spans.addAll(c.spans);
            r.add(spaces(Math.max(0, inner - c.length())), SEC0).add(" ║", ALERT);
            tr.add(r.noPress());
        }
        tr.add(new TermView.Row().add("╚" + rep('═', COLS - 2) + "╝", ALERT));
        TermView top = new TermView(this, regular, bold);
        top.setTheme(theme, false);
        top.setContent(tr, null);
        box.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TermView buttons = new TermView(this, regular, bold);
        List<TermView.Row> br = new ArrayList<>();
        br.add(new TermView.Row().noPress());
        TermView.Row ok = new TermView.Row().add(" ► ", HOT)
                .add(aprs ? "[ DONE: RADIO IS ON " + aprsMhz() + " ]" : "[ DONE: RADIO IS ON MY NODE ]", HOT);
        ok.tap = c -> d.dismiss();
        TermView.Row back = new TermView.Row().add(" ► ", HOT)
                .add("[ OOPS, SWITCH BACK TO " + (aprs ? "PACKET" : "APRS") + " ]", DIM);
        back.tap = c -> {
            d.dismiss();
            toggleMode(false);
        };
        br.add(ok);
        if (aprs) {
            TermView.Row pick = new TermView.Row().add(" ► ", HOT).add("[ OTHER REGION OR FREQUENCY ]", SEC0);
            pick.tap = c -> {
                d.dismiss();
                go("aprsfreq");
            };
            br.add(pick);
        }
        br.add(back);
        buttons.setTheme(theme, false);
        buttons.setContent(br, null);
        box.addView(buttons);

        d.setContentView(box);
        Window win = d.getWindow();
        if (win != null) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.BLACK);
            bg.setStroke(dp(3), theme.color(ALERT));
            win.setBackgroundDrawable(bg);
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        d.show();
    }

    private static TermView.Row boxCenter(String text, int tok, boolean inv, int width) {
        String t = fit(text, width);
        return new TermView.Row().add(spaces(Math.max(0, (width - t.length()) / 2)), SEC0).add(t, tok, true, inv);
    }

    private String ago(long seconds) {
        if (seconds < 0) return "never";
        if (seconds < 60) return seconds + " s ago";
        if (seconds < 3600) return seconds / 60 + " min ago";
        return seconds / 3600 + " h ago";
    }

    private static String shortAge(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + "s";
        if (s < 3600) return s / 60 + "m";
        if (s < 86400) return s / 3600 + "h";
        return s / 86400 + "d";
    }

    /** Our position for distances: fixed spot or GPS. */
    private android.location.Location here() {
        return PacketMonitor.get().aprs.position();
    }

    private void aprsSection(List<TermView.Row> rows) {
        AprsEngine a = PacketMonitor.get().aprs;
        int sA = HrlTheme.sec(0);
        List<TermView.Row> ap = new ArrayList<>();
        ap.add(item(sA, 1, "Stations heard", SEC0, "[" + a.stations.size() + "]", HOT, c -> go("aprs")));
        int unread = a.messenger.unread();
        ap.add(item(sA, 2, "Messages", SEC0, unread > 0 ? "[" + unread + " NEW]" : "[" + a.messenger.conversations().size() + "]",
                unread > 0 ? ALERT : HOT, c -> go("aprsmsg")));
        long ago = a.lastBeaconAgo();
        ap.add(item(sA, 3, "Beacon now", SEC0, ago < 0 ? null : ago(ago), SUB, c -> beaconNow()));
        String rate = aprsRate();
        String rTag = rate.equals("smart") ? "◄ SMART ►" : rate.equals("off") ? "◄ OFF ►" : "◄ " + rate + " min ►";
        final String rt = rTag;
        ap.add(item(sA, 4, "Beacon rate", SEC0, rTag, HOT, c -> stepRate(c, rt)));
        boolean fixed = parseLatLon(prefs.getString(KEY_AFIXED, "")) != null;
        ap.add(item(sA, 5, "Position", SEC0, fixed ? "fixed" : "GPS " + a.gpsState(), SUB, c -> editPosition()));
        String sym = aprsSym();
        ap.add(item(sA, 6, "Symbol", SEC0, fit(Aprs.symbolName(sym.charAt(0), sym.charAt(1)), 16), SUB, c -> go("aprssym")));
        String ac = aprsCall();
        ap.add(item(sA, 7, "APRS call", SEC0, ac.isEmpty() ? "none" : ac, ac.isEmpty() ? ALERT : SUB, c -> editAprsCall()));
        String path = prefs.getString(KEY_APATH, DEFAULT_PATH);
        ap.add(item(sA, 8, "Path", SEC0, path.isEmpty() ? "direct" : fit(path, 16), SUB, c -> editPath()));
        ap.add(item(sA, 9, "Beacon comment", SEC0, null, HOT, c -> editComment()));
        boolean tak = prefs.getBoolean(KEY_ATAK, true);
        ap.add(item(sA, 0, "Share with APRS2TAK", SEC0, tak ? "[ON]" : "[OFF]", tak ? HOT : DIM, c -> toggleTak()));
        section(rows, sA, 'A', "APRS", ap);
    }

    private void aprsStatus(List<TermView.Row> st) {
        AprsEngine a = PacketMonitor.get().aprs;
        st.add(label("APRS").add(a.stations.size() + " stations", SEC0, false)
                .add("  ·  " + a.messenger.unread() + " new msg", a.messenger.unread() > 0 ? ALERT : SEC0, false));
        st.add(label("FREQ").add(aprsMhz() + " MHz", HOT).add("  ·  " + fit(aprsWhere(), 14), SUB, false));
        String g = a.gpsState();
        boolean good = g.startsWith("±") || g.equals("fix") || g.equals("fixed");
        st.add(label("GPS").add(g, good ? HOT : g.equals("searching") ? STN : DIM));
        long ago = a.lastBeaconAgo();
        st.add(label("BEACON").add(ago(ago), ago < 0 ? DIM : SEC0, false)
                .add("  ·  " + (aprsRate().equals("smart") ? "smart" : aprsRate().equals("off") ? "manual" : "every " + aprsRate() + " min"), SUB, false));
    }

    private void beaconNow() {
        AprsEngine a = PacketMonitor.get().aprs;
        if (!PacketMonitor.get().isRunning()) {
            showMessage("Start the monitor first (MONITOR 1)", ALERT);
            return;
        }
        String err = a.beacon(true);
        if (err != null) showMessage(err, ALERT);
        else showMessage("Beacon sent as " + aprsCall(), HOT);
        render(false);
    }

    private void stepRate(int col, String tag) {
        int left = COLS - 2 - tag.length();
        int dir = (col >= left - 1 && col <= left + 1) ? -1 : 1;
        String cur = aprsRate();
        int idx = 0;
        for (int i = 0; i < RATES.length; i++) if (RATES[i].equals(cur)) idx = i;
        idx = Math.max(0, Math.min(RATES.length - 1, idx + dir));
        String r = RATES[idx];
        prefs.edit().putString(KEY_ARATE, r).apply();
        applyAprsSettings();
        render(false);
        showMessage(r.equals("smart") ? "Smart beaconing: slow when parked, faster when moving"
                : r.equals("off") ? "Beacons only when you tap Beacon now" : "Beacon every " + r + " min", HOT);
    }

    private void editPosition() {
        textDialog("POSITION", "Leave blank to use the phone's GPS. For a home station, type a fixed "
                        + "spot as latitude, longitude, for example  34.0522, -118.2437",
                prefs.getString(KEY_AFIXED, ""), false, false, v -> {
                    if (!v.isEmpty() && parseLatLon(v) == null) {
                        showMessage("Use latitude, longitude like 34.0522, -118.2437", ALERT);
                        return false;
                    }
                    prefs.edit().putString(KEY_AFIXED, v).apply();
                    applyAprsSettings();
                    if (v.isEmpty() && !locationOk()) {
                        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
                    }
                    render(false);
                    showMessage(v.isEmpty() ? "Position from GPS" : "Fixed position saved", HOT);
                    return true;
                });
    }

    private void editAprsCall() {
        textDialog("APRS CALL", "Your call sign and SSID for APRS, for example N0CALL-7 (handheld) or "
                        + "N0CALL-9 (car). Blank = the terminal call.", prefs.getString(KEY_ACALL, ""), false, true,
                v -> {
                    if (!v.isEmpty() && !v.matches(TermSession.CALL_RX)) {
                        showMessage("Use a call sign like N0CALL-7", ALERT);
                        return false;
                    }
                    prefs.edit().putString(KEY_ACALL, v).apply();
                    applyAprsSettings();
                    render(false);
                    showMessage("APRS call: " + aprsCall(), HOT);
                    return true;
                });
    }

    private void editPath() {
        textDialog("APRS PATH", "Digipeater path, comma separated. WIDE1-1,WIDE2-1 suits most places. "
                        + "WIDE2-1 in a car in a busy area. Blank = direct (no digipeating).",
                prefs.getString(KEY_APATH, DEFAULT_PATH), false, false, v -> {
                    String p = v.trim().toUpperCase(Locale.US).replace(" ", "");
                    if (!p.isEmpty()) {
                        String[] parts = p.split(",");
                        if (parts.length > 3) {
                            showMessage("Three hops at most. Long paths flood the channel", ALERT);
                            return false;
                        }
                        for (String h : parts) {
                            if (!h.matches("[A-Z0-9]{1,6}(-[0-9]{1,2})?")) {
                                showMessage("\"" + h + "\" isn't a digipeater alias like WIDE1-1", ALERT);
                                return false;
                            }
                        }
                    }
                    prefs.edit().putString(KEY_APATH, p).apply();
                    applyAprsSettings();
                    render(false);
                    showMessage(p.isEmpty() ? "Path: direct" : "Path: " + p, HOT);
                    return true;
                });
    }

    private void editComment() {
        textDialog("BEACON COMMENT", "Text sent with every beacon, for example a frequency you monitor "
                        + "or a short note. Keep it short: it costs airtime.",
                prefs.getString(KEY_ACOMMENT, "PocketPacket"), false, false, v -> {
                    String c = v.replace("|", "/").replace("~", "-");
                    if (c.length() > 43) {
                        showMessage("43 characters at most (" + c.length() + " now)", ALERT);
                        return false;
                    }
                    prefs.edit().putString(KEY_ACOMMENT, c).apply();
                    applyAprsSettings();
                    render(false);
                    showMessage("Comment saved", HOT);
                    return true;
                });
    }

    private void toggleTak() {
        boolean on = !prefs.getBoolean(KEY_ATAK, true);
        prefs.edit().putBoolean(KEY_ATAK, on).apply();
        applyAprsSettings();
        render(false);
        showMessage(on ? "Positions shared with APRS2TAK" : "Not sharing positions", HOT);
    }

    // ---------------------------------------------------------------- stations heard

    private void buildAprs(List<TermView.Row> rows, List<TermView.Img> imgs) {
        AprsEngine a = PacketMonitor.get().aprs;
        pageHeader(rows, imgs, "APRS STATIONS", "Heard on the air, newest first");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        c.add(button("APRS frequency: " + aprsMhz() + " MHz", SEC0, () -> go("aprsfreq")));
        c.add(new TermView.Row().noPress());
        List<AprsStations.Station> list = a.stations.all();
        android.location.Location me = here();
        if (list.isEmpty()) {
            for (String l : wrap(PacketMonitor.get().isRunning()
                    ? "Nothing heard yet. Is the radio on " + aprsMhz() + " with squelch at 0?"
                    : "Start the monitor (MONITOR 1) to hear stations.", W)) {
                c.add(new TermView.Row().add(l, DIM).noPress());
            }
        }
        long now = System.currentTimeMillis();
        for (final AprsStations.Station s : list) {
            String dist = "";
            if (me != null && s.hasPos) {
                double mi = Aprs.miles(me.getLatitude(), me.getLongitude(), s.lat, s.lon);
                String d = mi < 10 ? String.format(Locale.US, "%.1f", mi) : String.valueOf(Math.round(mi));
                dist = d + "mi " + Aprs.compass(Aprs.bearing(me.getLatitude(), me.getLongitude(), s.lat, s.lon));
            } else if (!s.hasPos) {
                dist = "no pos";
            }
            boolean obj = s.type == Aprs.Type.OBJECT || s.type == Aprs.Type.ITEM;
            TermView.Row r = new TermView.Row().add(pad(fit(s.name, 10), 10), obj ? SUB : STN, true)
                    .add(pad(dist, 12), SEC0, false)
                    .add(pad(shortAge(now - s.last), 4), DIM)
                    .add(pad(fit(s.speed > 0 ? Math.round(s.speed * 1.15078) + "mph" : "", 6), 6), SUB, false);
            r.tap = col -> go("aprsst:" + s.name);
            r.pressTok = SEC0;
            c.add(r);
            String sub = Aprs.symbolName(s.symTable, s.symCode);
            String note = !s.status.isEmpty() ? s.status : s.comment;
            if (!s.micE.isEmpty() && !s.micE.equals("Off Duty")) sub += " · " + s.micE;
            if (!note.isEmpty()) sub += " · " + note;
            if (obj) sub = (s.type == Aprs.Type.OBJECT ? "object" : "item") + " from " + s.source + " · " + sub;
            TermView.Row nr = new TermView.Row().add("  " + fit(sub, W - 2), DIM, false);
            nr.tap = r.tap;
            nr.pressTok = SEC0;
            c.add(nr);
        }
        c.add(new TermView.Row().noPress());
        if (!list.isEmpty()) {
            c.add(button("Clear the list", DIM, () -> {
                a.stations.clear();
                render(true);
            }));
            c.add(new TermView.Row().noPress());
        }
        frame(rows, c);
    }

    private void buildAprsStation(List<TermView.Row> rows, List<TermView.Img> imgs, String name) {
        AprsEngine a = PacketMonitor.get().aprs;
        final AprsStations.Station s = a.stations.get(name);
        pageHeader(rows, imgs, name, s == null ? "Not in the list any more" : Aprs.symbolName(s.symTable, s.symCode));
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        if (s == null) {
            c.add(new TermView.Row().add("This station was cleared or deleted.", DIM).noPress());
            frame(rows, c);
            return;
        }
        long now = System.currentTimeMillis();
        if (s.type == Aprs.Type.OBJECT || s.type == Aprs.Type.ITEM) {
            kv(c, "TYPE", (s.type == Aprs.Type.OBJECT ? "Object" : "Item") + " from " + s.source, SUB);
        }
        if (s.hasPos) {
            kv(c, "LAT", String.format(Locale.US, "%.5f  (%s)", s.lat, Aprs.formatLat(s.lat)), SEC0);
            kv(c, "LON", String.format(Locale.US, "%.5f  (%s)", s.lon, Aprs.formatLon(s.lon)), SEC0);
            android.location.Location me = here();
            if (me != null) {
                double mi = Aprs.miles(me.getLatitude(), me.getLongitude(), s.lat, s.lon);
                int b = Aprs.bearing(me.getLatitude(), me.getLongitude(), s.lat, s.lon);
                kv(c, "FROM YOU", String.format(Locale.US, "%.1f mi  %d° %s", mi, b, Aprs.compass(b)), HOT);
            }
            if (s.speed > 0 || s.course >= 0) {
                kv(c, "MOVING", (s.speed >= 0 ? Math.round(s.speed * 1.15078) + " mph" : "") +
                        (s.course >= 0 ? "  heading " + s.course + "° " + Aprs.compass(s.course) : ""), SEC0);
            }
            if (s.altitude != Integer.MIN_VALUE) kv(c, "ALTITUDE", s.altitude + " ft", SEC0);
        } else {
            kv(c, "POSITION", "none sent yet", DIM);
        }
        if (!s.micE.isEmpty()) kv(c, "MIC-E", s.micE, s.micE.equals("Emergency") ? ALERT : SEC0);
        if (!s.comment.isEmpty()) kv(c, "COMMENT", s.comment, SUB);
        if (!s.status.isEmpty()) kv(c, "STATUS", s.status, SUB);
        kv(c, "HEARD", s.count + " times  ·  last " + shortAge(now - s.last) + " ago", SEC0);
        kv(c, "PATH", s.path.isEmpty() ? "direct" : s.path, DIM);
        c.add(new TermView.Row().noPress());
        boolean station = s.type != Aprs.Type.OBJECT && s.type != Aprs.Type.ITEM;
        final String to = station ? s.name : s.source;
        c.add(button("Message " + to, HOT, () -> go("chat:" + to)));
        if (s.hasPos) c.add(button("Open in a map app", SEC0, () -> openMap(s)));
        c.add(new TermView.Row().noPress());
        c.add(new TermView.Row().add("RECENT PACKETS", HOT, true).noPress());
        for (String p : s.packets) {
            for (String l : wrap(p.replaceAll("[\\x00-\\x1f\\x7f]", "·"), W)) c.add(new TermView.Row().add(l, DIM, false).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void kv(List<TermView.Row> c, String k, String v, int tok) {
        List<String> parts = wrap(v, W - 10);
        if (parts.isEmpty()) parts.add("");
        for (int i = 0; i < parts.size(); i++) {
            c.add(new TermView.Row().add(pad(i == 0 ? k : "", 10), DIM, true).add(parts.get(i), tok, false).noPress());
        }
    }

    private void openMap(AprsStations.Station s) {
        String label = Uri.encode(s.name);
        Uri u = Uri.parse(String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)", s.lat, s.lon, s.lat, s.lon, label));
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (Exception e) {
            showMessage("No map app on this phone", ALERT);
        }
    }

    // ---------------------------------------------------------------- messages

    private void buildAprsMessages(List<TermView.Row> rows, List<TermView.Img> imgs) {
        AprsEngine a = PacketMonitor.get().aprs;
        pageHeader(rows, imgs, "APRS MESSAGES", "As " + (aprsCall().isEmpty() ? "(no APRS call)" : aprsCall()));
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        c.add(button("New message", HOT, this::newAprsMessage));
        c.add(button("Weather request", SEC0, this::openWeather));
        c.add(button("Winlink email", SEC0, () -> go("wlaprs")));
        c.add(new TermView.Row().noPress());
        List<String> convos = a.messenger.conversations();
        if (convos.isEmpty()) c.add(new TermView.Row().add("No messages yet.", DIM).noPress());
        long nowE = android.os.SystemClock.elapsedRealtime();
        for (final String other : convos) {
            List<AprsMessenger.Msg> ms = a.messenger.messages(other);
            AprsMessenger.Msg last = ms.isEmpty() ? null : ms.get(ms.size() - 1);
            int un = a.messenger.unread(other);
            TermView.Row r = new TermView.Row().add(pad(fit(other, 10), 10), STN, true)
                    .add(un > 0 ? pad(un + " new", 8) : spaces(8), ALERT, true)
                    .add(last == null ? "" : shortAge(nowE - last.time) + " ago", DIM);
            r.tap = col -> go("chat:" + other);
            r.pressTok = SEC0;
            c.add(r);
            if (last != null) {
                TermView.Row t = new TermView.Row().add("  " + (last.outgoing ? "you: " : "") + fit(last.text, W - 8), DIM, false);
                t.tap = r.tap;
                t.pressTok = SEC0;
                c.add(t);
            }
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void newAprsMessage() {
        textDialog("NEW MESSAGE", "Who to? A call sign with SSID, for example N0CALL-5.", "", false, true, v -> {
            if (!v.matches(TermSession.CALL_RX)) {
                showMessage("Use a call sign like N0CALL-5", ALERT);
                return false;
            }
            go("chat:" + v);
            showKeyboard();
            return true;
        });
    }

    private void buildChat(List<TermView.Row> rows, List<TermView.Img> imgs, String other) {
        AprsEngine a = PacketMonitor.get().aprs;
        a.messenger.markRead(other);
        pageHeader(rows, imgs, "MSG " + other, "As " + aprsCall() + "  ·  67 characters each");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        List<AprsMessenger.Msg> ms = a.messenger.messages(other);
        if (WxRequest.service(other) != null) weatherHint(c, other, ms);
        if (ms.isEmpty()) {
            for (String l : wrap("No messages with " + other + " yet. Type below and press Enter.", W)) {
                c.add(new TermView.Row().add(l, DIM).noPress());
            }
        }
        long nowE = android.os.SystemClock.elapsedRealtime();
        for (AprsMessenger.Msg m : ms) {
            String head;
            int tok;
            if (m.outgoing) {
                String state = m.acked ? "✓ delivered" : m.rejected ? "✗ rejected" : m.failed ? "✗ no ack" : m.stopped ? "stopped"
                        : "sending (" + m.tries + "/5)";
                head = "you  ·  " + shortAge(nowE - m.time) + " ago  ·  " + state;
                tok = m.acked ? HOT : (m.failed || m.rejected) ? ALERT : m.stopped ? DIM : STN;
            } else {
                head = other + "  ·  " + shortAge(nowE - m.time) + " ago";
                tok = SUB;
            }
            c.add(new TermView.Row().add(fit(head, W), tok, true).noPress());
            for (String l : wrap(m.text, W - 2)) {
                c.add(new TermView.Row().add(m.outgoing ? "> " : "  ", DIM).add(l, m.outgoing ? SEC0 : STN, !m.outgoing).noPress());
            }
            c.add(new TermView.Row().noPress());
        }
        frame(rows, c);
    }

    private void sendAprsMessage(String other, String text) {
        text = text.trim();
        if (text.isEmpty()) return;
        PacketMonitor m = PacketMonitor.get();
        String no = cantSendAprs();
        if (no != null) {
            showMessage(no, ALERT);
            input.setText(text);
            return;
        }
        // long text goes as several messages, split at spaces
        while (!text.isEmpty()) {
            String part = text;
            if (part.length() > 67) {
                int cut = part.lastIndexOf(' ', 67);
                if (cut < 30) cut = 67;
                part = text.substring(0, cut);
            }
            m.aprs.messenger.send(other, part.trim());
            text = text.substring(part.length()).trim();
        }
        prefs.edit().putInt(KEY_AMSGID, m.aprs.messenger.nextId()).apply();
        render(false);
        scrollToBottom();
    }

    /** Why an APRS message can't go out right now, or null. */
    private String cantSendAprs() {
        if (!PacketMonitor.get().isRunning()) return "Start the monitor first (MONITOR 1)";
        if (aprsCall().isEmpty()) return "Set your APRS call first (APRS 7)";
        if (!aprsMode()) return "Switch to APRS mode first (MODE on the main screen)";
        return null;
    }

    // ---------------------------------------------------------------- weather by APRS message

    static final String KEY_WXSVC = "wxService", KEY_WXPLACE = "wxPlace", KEY_WXGRID = "wxGrid", KEY_WXTOWN = "wxTown",
            KEY_WXZIP = "wxZip", KEY_WXWHEN = "wxWhen", KEY_WXREPORT = "wxReport";
    private static final int WX_BEACON_S = 30 * 60;      // a beacon older than this may be out of date

    private void openWeather() {
        go("wx");
        if (wxPlace(wxService()) == WxRequest.Place.GPS) wxLocate();
    }

    private WxRequest.Service wxService() {
        WxRequest.Service s = WxRequest.service(prefs.getString(KEY_WXSVC, ""));
        return s == null ? WxRequest.Service.WXBOT : s;
    }

    /** The kind of place picked, if this service takes it; else the first kind it does take. */
    private WxRequest.Place wxPlace(WxRequest.Service s) {
        String saved = prefs.getString(KEY_WXPLACE, "");
        for (WxRequest.Place p : s.places) if (p.name().equals(saved)) return p;
        return s.places[0];
    }

    private static String wxKey(WxRequest.Place p) {
        return p == WxRequest.Place.GRID ? KEY_WXGRID : p == WxRequest.Place.TOWN ? KEY_WXTOWN : KEY_WXZIP;
    }

    /** {lat, lon, millis}: the fixed position or the beacon's GPS, else the finder's last one. */
    private double[] wxPosition() {
        android.location.Location l = here();
        if (l != null) return new double[]{l.getLatitude(), l.getLongitude(), System.currentTimeMillis()};
        return lastPosition();
    }

    private void wxLocate() {
        double[] p = wxPosition();
        if (p == null || System.currentTimeMillis() - p[2] > FIND_FRESH) locate();
    }

    /** What to send as the place, or null if there isn't one yet. */
    private String wxPlaceText(WxRequest.Place p) {
        if (p == WxRequest.Place.BEACON) return "";
        if (p == WxRequest.Place.GPS) {
            double[] at = wxPosition();
            return at == null ? null : WxRequest.position(at[0], at[1]);
        }
        return WxRequest.cleanPlace(p, prefs.getString(wxKey(p), ""));
    }

    private void buildWeather(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "WEATHER REQUEST", "By APRS message, as " + (aprsCall().isEmpty() ? "(no APRS call)" : aprsCall()));
        List<TermView.Row> c = new ArrayList<>();
        final WxRequest.Service s = wxService();
        c.add(new TermView.Row().noPress());
        c.add(new TermView.Row().add("SERVICE", DIM, true).noPress());
        for (final WxRequest.Service x : WxRequest.Service.values()) {
            c.add(choice(x == s, x.name(), () -> {
                prefs.edit().putString(KEY_WXSVC, x.name()).apply();
                if (wxPlace(x) == WxRequest.Place.GPS) wxLocate();
                render(false);
            }));
            for (String l : wrap(x.about, W - 4)) c.add(new TermView.Row().add("    " + l, DIM, false).noPress());
        }
        c.add(new TermView.Row().noPress());

        final WxRequest.Place place = wxPlace(s);
        c.add(new TermView.Row().add("PLACE", DIM, true).noPress());
        for (final WxRequest.Place p : s.places) {
            String v = p == WxRequest.Place.GPS || p == WxRequest.Place.BEACON ? "" : prefs.getString(wxKey(p), "");
            c.add(choice(p == place, p.label + (v.isEmpty() ? "" : ": " + v), () -> pickWxPlace(p)));
        }
        if (place == WxRequest.Place.GPS) {
            double[] at = wxPosition();
            kv(c, "", here() != null ? "Your APRS position" : gpsText(at), at == null ? ALERT : SUB);
        }
        c.add(new TermView.Row().noPress());

        final String report = WxRequest.pick(s.reports, prefs.getString(KEY_WXREPORT, ""));
        final String when = WxRequest.pick(s.whens, prefs.getString(KEY_WXWHEN, ""));
        if (s.usesWhen(report)) c.add(stepper("WHEN", when, by -> {
            prefs.edit().putString(KEY_WXWHEN, WxRequest.step(s.whens, when, by)).apply();
            render(false);
        }));
        c.add(stepper("REPORT", report, by -> {
            prefs.edit().putString(KEY_WXREPORT, WxRequest.step(s.reports, report, by)).apply();
            render(false);
        }));
        c.add(new TermView.Row().noPress());

        if (s.needsBeacon()) {
            long ago = PacketMonitor.get().aprs.lastBeaconAgo();
            boolean stale = ago < 0 || ago > WX_BEACON_S;
            for (String l : wrap(ago < 0 ? "! " + s + " goes by the last position beacon the APRS network heard from you. You haven't sent "
                    + "one since PocketPacket started, so send one first."
                    : "! " + s + " goes by the last position beacon the APRS network heard from you. Yours went out " + ago(ago)
                    + (stale ? ": send a new one first." : "."), W)) {
                c.add(new TermView.Row().add(l, stale ? ALERT : SUB, false).noPress());
            }
            c.add(button("Beacon now", stale ? HOT : SEC0, this::beaconNow));
            c.add(new TermView.Row().noPress());
        }

        final String at = wxPlaceText(place);
        if (at == null) {
            kv(c, "MESSAGE", place == WxRequest.Place.GPS ? "waiting for your position" : "pick a place first", ALERT);
        } else {
            final String text = WxRequest.message(s, at, when, report);
            c.add(new TermView.Row().add("THIS GOES OUT ON THE AIR", DIM, true).noPress());
            kv(c, "TO", s.name(), HOT);
            kv(c, "MESSAGE", text, HOT);
            c.add(new TermView.Row().noPress());
            c.add(button("Send it", HOT, () -> sendWeather(s, text)));
        }
        if (!PacketMonitor.get().aprs.messenger.messages(s.name()).isEmpty()) {
            c.add(button("Requests and replies", SEC0, () -> go("chat:" + s.name())));
        }
        c.add(new TermView.Row().noPress());
        for (String l : wrap("Needs an APRS igate in range: it passes your request to the internet, where " + s + " is. The answer has to "
                + "come back over the air the same way, and in some areas igates don't pass replies back to RF. Then you may see "
                + "\u2713 delivered or nothing at all, and no forecast. Everything you send can be read by anyone, including the place.", W)) {
            c.add(new TermView.Row().add(l, DIM, false).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private TermView.Row choice(boolean on, String name, Runnable action) {
        TermView.Row r = new TermView.Row().add(on ? "[x] " : "[ ] ", on ? HOT : SEC0).add(fit(name, W - 4), on ? HOT : STN, on);
        r.tap = col -> action.run();
        r.pressTok = SEC0;
        return r;
    }

    private interface Step {
        void by(int n);
    }

    /** "WHEN      \u25c4 tonight \u25ba": the left half goes back, the right half forward. */
    private TermView.Row stepper(String name, String value, Step step) {
        String v = "\u25c4 " + value + " \u25ba";
        final int left = 2 + 10, mid = left + v.length() / 2;      // 2 for the frame around it
        TermView.Row r = new TermView.Row().add(pad(name, 10), DIM, true).add(v, HOT);
        r.tap = col -> step.by(col >= left && col < mid ? -1 : 1);
        r.pressTok = SEC0;
        return r;
    }

    private void pickWxPlace(WxRequest.Place p) {
        if (p == WxRequest.Place.GPS || p == WxRequest.Place.BEACON) {
            prefs.edit().putString(KEY_WXPLACE, p.name()).apply();
            if (p == WxRequest.Place.GPS) wxLocate();
            render(false);
            return;
        }
        String info = p == WxRequest.Place.GRID ? "4 or 6 characters, like DM13 or DM13KD."
                : p == WxRequest.Place.TOWN ? "Town, then a comma and the state's two letters. For example: Boston, MA"
                : "A 5-digit US ZIP code.";
        String wrong = p == WxRequest.Place.GRID ? "Grid squares look like DM13 or DM13KD"
                : p == WxRequest.Place.TOWN ? "Type it like Boston, MA" : "ZIP codes have 5 digits";
        textDialog(p.label.toUpperCase(Locale.US), info, prefs.getString(wxKey(p), ""), false, p == WxRequest.Place.GRID, v -> {
            String clean = WxRequest.cleanPlace(p, v);
            if (clean == null) {
                showMessage(wrong, ALERT);
                return false;
            }
            prefs.edit().putString(KEY_WXPLACE, p.name()).putString(wxKey(p), clean).apply();
            render(false);
            return true;
        });
    }

    private void sendWeather(WxRequest.Service s, String text) {
        String no = cantSendAprs();
        if (no != null) {
            showMessage(no, ALERT);
            return;
        }
        if (PacketMonitor.get().aprs.messenger.sending(s.name(), text)) {
            showMessage("That request is still being sent", ALERT);
            return;
        }
        go("chat:" + s.name());
        sendAprsMessage(s.name(), text);
    }

    /** At the top of a weather service's messages: what no answer means. */
    private void weatherHint(List<TermView.Row> c, String service, List<AprsMessenger.Msg> ms) {
        AprsMessenger.Msg ask = null;
        boolean answered = false;
        for (AprsMessenger.Msg m : ms) {
            if (m.outgoing) {
                ask = m;
                answered = false;
            } else if (ask != null) answered = true;
        }
        c.add(button("New weather request", SEC0, () -> {
            if (!stack.isEmpty() && stack.peek().equals("wx")) onBackPressed();
            else openWeather();
        }));
        c.add(new TermView.Row().noPress());
        if (ask == null || answered) return;
        String t = ask.failed ? "No ack. Either no igate heard you, or igates here don't pass replies back to RF."
                : ask.rejected ? service + " turned the request down."
                : ask.acked ? service + " has your request. If no forecast shows up in a few minutes, the reply wasn't passed back to RF here."
                : "Waiting for " + service + ". It can take a minute or two.";
        for (String l : wrap(t, W)) c.add(new TermView.Row().add(l, ask.failed || ask.rejected ? ALERT : SUB, false).noPress());
        c.add(new TermView.Row().noPress());
    }

    // ---------------------------------------------------------------- symbol picker

    private void buildSymbols(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "APRS SYMBOL", "How your beacons show on maps");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row());
        String cur = aprsSym();
        for (final String[] s : SYMBOLS) {
            boolean on = s[0].equals(cur);
            TermView.Row r = new TermView.Row().add(on ? "[x] " : "[ ] ", on ? HOT : SEC0)
                    .add(s[0] + "  ", DIM).add(s[1], on ? HOT : SEC0, on);
            r.tap = col -> setSymbol(s[0]);
            r.pressTok = SEC0;
            c.add(r);
        }
        c.add(new TermView.Row());
        c.add(button("Type any symbol (2 characters)", SEC0, () -> textDialog("SYMBOL",
                "Table then code, from the APRS symbol chart. For example /[ person, /> car, \\a ARES.",
                cur, false, false, v -> {
                    if (v.length() != 2 || v.charAt(1) < '!' || v.charAt(1) > '~') {
                        showMessage("Two characters, like /> or \\a", ALERT);
                        return false;
                    }
                    setSymbol(v);
                    return true;
                })));
        c.add(new TermView.Row());
        frame(rows, c);
    }

    private void setSymbol(String s) {
        prefs.edit().putString(KEY_ASYM, s).apply();
        applyAprsSettings();
        render(false);
        showMessage("Symbol: " + Aprs.symbolName(s.charAt(0), s.charAt(1)), HOT);
    }

    // ---------------------------------------------------------------- saved stations

    private void buildStations(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "SAVED STATIONS", "Tap one to connect");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        List<TermSession.Target> list = stations();
        if (list.isEmpty()) c.add(new TermView.Row().add("No stations saved yet.", DIM).noPress());
        int n = 1;
        for (final TermSession.Target t : list) {
            TermView.Row r = new TermView.Row().add("[", SEC0, false).add(String.valueOf(n % 10), HOT)
                    .add("] " + pad(t.call, 10), SEC0).add(fit(t.via.length > 0 ? "via " + String.join(",", t.via) : "", W - 15), SUB, false);
            r.tap = col -> {
                // back to the terminal and connect
                while (!stack.isEmpty() && !screen.equals("term")) screen = stack.pop();
                if (!screen.equals("term")) {
                    stack.clear();
                    stack.push("main");
                    screen = "term";
                }
                render(true);
                scrollToBottom();
                if (!PacketMonitor.get().link().isIdle()) session().add("Already connected - /d first", TermSession.Kind.ERR);
                else doConnect(t);
                render(false);
            };
            r.pressTok = SEC0;
            c.add(r);
            if (!t.note.isEmpty()) {
                TermView.Row nr = new TermView.Row().add("    " + fit(t.note, W - 4), DIM, false);
                nr.tap = r.tap;
                nr.pressTok = SEC0;
                c.add(nr);
            }
            n++;
        }
        c.add(new TermView.Row().noPress());
        c.add(button("Find nodes near me", HOT, this::openNodeFinder));
        c.add(button("Add a station", SEC0, this::addStation));
        c.add(button("Edit the list", SEC0, this::editStations));
        c.add(new TermView.Row().noPress());
        for (String l : wrap("One per line:  CALL-SSID  via DIGI,DIGI  # note", W)) {
            c.add(new TermView.Row().add(l, DIM).noPress());
        }
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    private void addStation() {
        textDialog("ADD A STATION", "Call sign and SSID, then optional: via DIGI,DIGI and # a note. "
                        + "For example:  N0CALL-5 via MYNODE # Hilltop", "", false, false,
                v -> {
                    if (v.trim().isEmpty()) return true;
                    if (TermSession.parseTarget(v) == null) {
                        showMessage("Use a call sign like N0CALL-5, then optional via and # note", ALERT);
                        return false;
                    }
                    String cur = prefs.getString(KEY_STATIONS, DEFAULT_STATIONS);
                    if (!cur.isEmpty() && !cur.endsWith("\n")) cur += "\n";
                    prefs.edit().putString(KEY_STATIONS, cur + v.trim() + "\n").apply();
                    render(false);
                    showMessage("Saved " + TermSession.parseTarget(v).call, HOT);
                    return true;
                });
    }

    private void editStations() {
        textDialog("SAVED STATIONS", "One per line:  CALL-SSID  via DIGI,DIGI  # note.  Lines starting with # are skipped.",
                prefs.getString(KEY_STATIONS, DEFAULT_STATIONS), true, false,
                v -> {
                    prefs.edit().putString(KEY_STATIONS, v).apply();
                    render(false);
                    showMessage(TermSession.parseStations(v).size() + " stations saved", HOT);
                    return true;
                });
    }

    private void editTermCall() {
        if (!PacketMonitor.get().link().isIdle()) {
            showMessage("Disconnect first, then change the terminal call", ALERT);
            return;
        }
        textDialog("TERMINAL CALL", "The call sign and SSID the terminal transmits as, for example N0CALL-7. "
                        + "Use an SSID your node, BBS and other stations don't use.", termCall(), false, true,
                v -> {
                    if (!v.isEmpty() && !v.matches(TermSession.CALL_RX)) {
                        showMessage("Use a call sign like N0CALL-7", ALERT);
                        return false;
                    }
                    prefs.edit().putString(KEY_TERMCALL, v).apply();
                    applyAprsSettings();
                    render(false);
                    showMessage(v.isEmpty() ? "Terminal call set from My callsign" : "Terminal call: " + v, HOT);
                    return true;
                });
    }

    /** The USB PTT setting's name: "AIOC DTR" when an AIOC is plugged in, otherwise "DigiRig RTS". */
    private String usbPttLabel() {
        return "AIOC".equals(UsbPtt.kind(this)) ? "AIOC DTR" : "DigiRig RTS";
    }

    private void togglePtt() {
        boolean rts = !rtsPtt();
        prefs.edit().putString(KEY_PTT, rts ? "rts" : "vox").apply();
        applyRadioSettings();
        render(false);
        boolean isAioc = "AIOC".equals(UsbPtt.kind(this));
        showMessage(!rts ? "PTT by the radio's VOX" : isAioc ? "PTT through the AIOC (DTR)" : "PTT through the DigiRig (RTS)", HOT);
        if (rts && UsbPtt.find(this) != null && !UsbPtt.hasPermission(this)) UsbPtt.requestPermission(this);
    }

    /** ◄ / ► on a stepper row; tapping the middle steps up. */
    private void stepTap(int col, String tag, String what) {
        int left = COLS - 2 - tag.length();
        int dir = (col >= left - 1 && col <= left + 1) ? -1 : 1;
        if (what.equals("tail")) {
            int cur = prefs.getInt(KEY_TXTAIL, 40), idx = 0;
            for (int i = 0; i < TXTAIL_STEPS.length; i++) if (TXTAIL_STEPS[i] <= cur) idx = i;
            idx = Math.max(0, Math.min(TXTAIL_STEPS.length - 1, idx + dir));
            prefs.edit().putInt(KEY_TXTAIL, TXTAIL_STEPS[idx]).apply();
            showMessage("TX tail " + TXTAIL_STEPS[idx] + " ms (raise it if your last packet gets cut off)", HOT);
        } else if (what.equals("delay")) {
            int cur = prefs.getInt(KEY_TXDELAY, 300), idx = 0;
            for (int i = 0; i < TXDELAY_STEPS.length; i++) if (TXDELAY_STEPS[i] <= cur) idx = i;
            idx = Math.max(0, Math.min(TXDELAY_STEPS.length - 1, idx + dir));
            prefs.edit().putInt(KEY_TXDELAY, TXDELAY_STEPS[idx]).apply();
            showMessage("TX delay " + TXDELAY_STEPS[idx] + " ms (time for the radio to key up)", HOT);
        } else {
            int v = Math.max(10, Math.min(100, prefs.getInt(KEY_TXLEVEL, 50) + dir * 10));
            prefs.edit().putInt(KEY_TXLEVEL, v).apply();
            showMessage("TX audio level " + v + "%", HOT);
        }
        applyRadioSettings();
        render(false);
    }

    interface TextResult {
        /** Return false to keep the dialog open. */
        boolean onSave(String value);
    }

    /** HRL-style text dialog (same look as the callsign dialog). */
    private void textDialog(String title, String info, String initial, boolean multiline, boolean caps, TextResult result) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.BLACK);
        int p = dp(8);
        box.setPadding(p, p, p, p);

        TermView top = new TermView(this, regular, bold);
        List<TermView.Row> tr = new ArrayList<>();
        tr.add(new TermView.Row().add("╭─ " + title + " " + rep('─', Math.max(0, COLS - title.length() - 5)) + "╮", SEC0));
        for (String w : wrap(info, COLS - 4)) {
            tr.add(new TermView.Row().add("│ ", SEC0).add(pad(w, COLS - 4), SEC0, false).add(" │", SEC0));
        }
        tr.add(new TermView.Row().add("╰" + rep('─', COLS - 2) + "╯", SEC0));
        top.setTheme(theme, false);
        top.setContent(tr, null);
        box.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText edit = new EditText(this);
        edit.setTypeface(bold);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, multiline ? 15 : 20);
        edit.setTextColor(theme.color(HOT));
        edit.setHintTextColor(theme.color(DIM));
        int type = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        if (caps) type |= InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS;
        if (multiline) type |= InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        edit.setInputType(type);
        if (caps) edit.setFilters(new InputFilter[]{new InputFilter.AllCaps(), new InputFilter.LengthFilter(9)});
        if (multiline) {
            edit.setMinLines(6);
            edit.setMaxLines(12);
            edit.setGravity(android.view.Gravity.TOP);
        } else {
            edit.setSingleLine(true);
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.BLACK);
        bg.setStroke(dp(2), theme.color(SEC0));
        edit.setBackground(bg);
        edit.setPadding(dp(12), dp(10), dp(12), dp(10));
        edit.setText(initial);
        edit.setSelection(edit.getText().length());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), dp(10), dp(4), dp(10));
        box.addView(edit, lp);

        TermView buttons = new TermView(this, regular, bold);
        List<TermView.Row> br = new ArrayList<>();
        TermView.Row save = new TermView.Row().add(" ► ", HOT).add("[ SAVE ]", HOT);
        save.tap = c -> {
            String v = edit.getText().toString();
            if (!multiline) v = v.trim();
            if (caps) v = v.toUpperCase(Locale.US);
            if (result.onSave(v)) d.dismiss();
        };
        TermView.Row clear = new TermView.Row().add(" ► ", HOT).add("[ CLEAR ]", SEC0);
        clear.tap = c -> edit.setText("");
        TermView.Row cancel = new TermView.Row().add(" ► ", HOT).add("[ CANCEL ]", DIM);
        cancel.tap = c -> d.dismiss();
        br.add(save);
        br.add(clear);
        br.add(cancel);
        buttons.setTheme(theme, false);
        buttons.setContent(br, null);
        box.addView(buttons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        d.show();
        edit.requestFocus();
    }

    // ---------------------------------------------------------------- help pages

    private void buildHelp(List<TermView.Row> rows, List<TermView.Img> imgs, String id) {
        pageHeader(rows, imgs, HelpText.title(id), HelpText.desc(id));
        frame(rows, helpRows(HelpText.page(id)));
    }

    private List<TermView.Row> helpRows(String[] lines) {
        List<TermView.Row> out = new ArrayList<>();
        out.add(new TermView.Row());
        for (String l : lines) {
            if (l.isEmpty()) {
                out.add(new TermView.Row());
            } else if (l.startsWith("# ")) {
                String t = " " + l.substring(2) + " ";
                out.add(new TermView.Row().add(spaces(Math.max(0, (W - t.length()) / 2)), SEC0)
                        .add(t, HOT, true, true));
                out.add(new TermView.Row());
            } else if (l.startsWith("@")) {
                int bar = l.indexOf('|');
                final String act = l.substring(1, bar);
                out.add(button(l.substring(bar + 1), HOT, () -> action(act)));
            } else if (l.startsWith("- ")) {
                addWrapped(out, l.substring(2), "· ", HOT, SEC0, false);
            } else if (l.startsWith("> ")) {
                addWrapped(out, l.substring(2), "► ", HOT, HOT, true);
            } else if (l.startsWith("! ")) {
                addWrapped(out, l.substring(2), "! ", ALERT, ALERT, true);
            } else if (l.length() > 2 && Character.isDigit(l.charAt(0)) && l.indexOf(". ") > 0
                    && l.indexOf(". ") <= 2) {
                int dot = l.indexOf(". ");
                addWrapped(out, l.substring(dot + 2), l.substring(0, dot + 1) + " ", HOT, SEC0, false);
            } else {
                for (String w : wrap(l, W)) out.add(new TermView.Row().add(w, SEC0, false));
            }
        }
        out.add(new TermView.Row());
        for (TermView.Row r : out) if (r.tap == null) r.noPress();
        return out;
    }

    private void addWrapped(List<TermView.Row> out, String text, String prefix, int prefixTok, int textTok,
                            boolean bold) {
        List<String> lines = wrap(text, W - prefix.length());
        for (int i = 0; i < lines.size(); i++) {
            TermView.Row r = new TermView.Row();
            if (i == 0) r.add(prefix, prefixTok, true);
            else r.add(spaces(prefix.length()), prefixTok);
            r.add(lines.get(i), textTok, bold);
            out.add(r);
        }
    }

    private void action(String a) {
        switch (a) {
            case "monitor": toggleMonitor(); break;
            case "log": go("log"); break;
            case "check": go("check"); break;
            case "battery": fixBattery(); break;
            case "notif": fixNotifications(); break;
            case "mic": requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_NOTIF); break;
            case "usb": UsbPtt.requestPermission(this); break;
            case "bton":
                if (!btPermitted()) requestBtPermission();
                else try {
                    startActivity(new Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE));
                } catch (Exception e) {
                    openBtSettings();
                }
                break;
            case "btperm": requestBtPermission(); break;
            case "btpick": go("btpick"); break;
            case "btsettings": openBtSettings(); break;
            case "loc": requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC); break;
            case "aprsfreq": go("aprsfreq"); break;
            case "aprsmode": if (!aprsMode()) toggleMode(); break;
            case "term": go("term"); break;
            case "github": openUrl(GITHUB); break;
            default:
                if (a.startsWith("help:")) go(a);
                break;
        }
    }

    // ---------------------------------------------------------------- system check

    private static final class Check {
        final String label, value, fix;
        final int status;

        Check(String label, String value, int status, String fix) {
            this.label = label;
            this.value = value;
            this.status = status;
            this.fix = fix;
        }
    }

    private List<Check> runChecks() {
        List<Check> out = btLink() ? runBtChecks() : runDigiChecks();
        if (aprsMode()) {
            boolean fixed = parseLatLon(prefs.getString(KEY_AFIXED, "")) != null;
            boolean loc = locationOk();
            out.add(new Check("APRS call", aprsCall().isEmpty() ? "none" : aprsCall(), aprsCall().isEmpty() ? ST_FAIL : ST_OK, null));
            if (fixed) {
                out.add(new Check("Position", "fixed", ST_OK, null));
            } else {
                boolean precise = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
                out.add(new Check("Location", !loc ? "not allowed" : precise ? "allowed" : "approximate only",
                        !loc ? ST_FAIL : precise ? ST_OK : ST_INFO, loc ? null : "loc"));
                String g = PacketMonitor.get().aprs.gpsState();
                boolean ok = g.startsWith("±") || g.equals("fix");
                out.add(new Check("GPS", g, ok ? ST_OK : ST_INFO, null));
            }
            out.add(new Check("Radio frequency", aprsMhz() + " MHz", ST_INFO, null));
        }
        return out;
    }

    private List<Check> runDigiChecks() {
        List<Check> out = new ArrayList<>();
        boolean usb = PacketMonitor.findUsbInput(this) != null;
        out.add(new Check("DigiRig", usb ? "USB audio found" : "not plugged in", usb ? ST_OK : ST_FAIL, null));
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        out.add(new Check("Audio permission", mic ? "allowed" : "ask on start", mic ? ST_OK : ST_INFO, mic ? null : "mic"));
        boolean notif = notificationsOn();
        out.add(new Check("Notifications", notif ? "allowed" : "off", notif ? ST_OK : ST_INFO, notif ? null : "notif"));
        boolean bat = batteryOk();
        out.add(new Check("Battery", bat ? "unrestricted" : "restricted", bat ? ST_OK : ST_FAIL, bat ? null : "battery"));
        PacketMonitor m = PacketMonitor.get();
        if (m.isRunning()) {
            out.add(new Check("Monitor", "running", ST_OK, null));
            boolean dr = m.input().startsWith("DigiRig");
            out.add(new Check("Listening on", dr ? "DigiRig" : "phone mic", dr ? ST_OK : ST_FAIL, null));
            out.add(new Check("Sample rate", m.sampleRate() + " Hz", ST_INFO, null));
        } else {
            out.add(new Check("Monitor", "stopped", ST_INFO, null));
        }
        if (rtsPtt()) {
            boolean chip = UsbPtt.find(this) != null;
            boolean perm = chip && UsbPtt.hasPermission(this);
            boolean isAioc = "AIOC".equals(UsbPtt.kind(this));
            out.add(new Check(isAioc ? "AIOC PTT" : "DigiRig PTT",
                    !chip ? "serial not found" : perm ? (isAioc ? "DTR ready" : "RTS ready") : "needs USB access",
                    !chip ? ST_FAIL : perm ? ST_OK : ST_INFO, chip && !perm ? "usb" : null));
        } else {
            out.add(new Check("PTT", "radio VOX", ST_INFO, null));
        }
        if (m.isRunning()) {
            out.add(new Check("RX audio", m.silent() ? "silenced (app?)" : rxSource() + " input",
                    m.silent() ? ST_FAIL : ST_OK, null));
        }
        String to = m.txOut();
        if (!to.isEmpty()) {
            out.add(new Check("TX audio out", m.txOutUsb() ? "DigiRig" : fit(to, 15),
                    m.txOutUsb() ? ST_OK : ST_FAIL, null));
        } else {
            out.add(new Check("TX audio out", "not sent yet", ST_INFO, null));
        }
        out.add(new Check("Radio squelch", "set it to 0", ST_INFO, null));
        if (rtsPtt()) out.add(new Check("Radio VOX", "set it to off", ST_INFO, null));
        out.add(new Check("Modem", "AFSK 1200 built in", ST_OK, null));
        return out;
    }

    private List<Check> runBtChecks() {
        List<Check> out = new ArrayList<>();
        out.add(new Check("Radio link", "Bluetooth TNC", ST_INFO, null));
        android.bluetooth.BluetoothAdapter a = BtTnc.adapter(this);
        boolean on = a != null && a.isEnabled();
        out.add(new Check("Bluetooth", a == null ? "not on phone" : on ? "on" : "off", on ? ST_OK : ST_FAIL, on ? null : "bton"));
        boolean perm = btPermitted();
        out.add(new Check("BT permission", perm ? "allowed" : "ask on start", perm ? ST_OK : ST_INFO, perm ? null : "btperm"));
        String n = prefs.getString(KEY_BTNAME, "");
        out.add(new Check("TNC picked", n.isEmpty() ? "none" : fit(n, 15), n.isEmpty() ? ST_FAIL : ST_OK, n.isEmpty() ? "btpick" : null));
        boolean notif = notificationsOn();
        out.add(new Check("Notifications", notif ? "allowed" : "off", notif ? ST_OK : ST_INFO, notif ? null : "notif"));
        boolean bat = batteryOk();
        out.add(new Check("Battery", bat ? "unrestricted" : "restricted", bat ? ST_OK : ST_FAIL, bat ? null : "battery"));
        PacketMonitor m = PacketMonitor.get();
        if (m.isRunning()) {
            boolean conn = m.input().startsWith("Bluetooth TNC (") && !m.input().contains("connecting");
            out.add(new Check("TNC link", conn ? "connected" : "connecting", conn ? ST_OK : ST_INFO, null));
        } else {
            out.add(new Check("Monitor", "stopped", ST_INFO, null));
        }
        out.add(new Check("TNC mode", "must be KISS", ST_INFO, null));
        return out;
    }

    private boolean btPermitted() {
        return Build.VERSION.SDK_INT < 31
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean btScanPermitted() {
        if (Build.VERSION.SDK_INT >= 31) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && btPermitted();
        }
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private static String tagText(int st) {
        switch (st) {
            case ST_OK: return "[ OK ]";
            case ST_FAIL: return "[FAIL]";
            case ST_INFO: return "[ -- ]";
            default: return "[ ?? ]";
        }
    }

    private static int tagTok(int st) {
        return st == ST_OK ? HOT : st == ST_FAIL ? ALERT : DIM;
    }

    private static String dots(String label, int width) {
        StringBuilder sb = new StringBuilder(fit(label, width - 1)).append(' ');
        while (sb.length() < width) sb.append('.');
        return sb.toString();
    }

    private void buildCheck(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "SYSTEM CHECK", "Is everything ready to listen?");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        List<Check> checks = runChecks();
        for (Check k : checks) {
            c.add(new TermView.Row().add(dots(k.label, 17) + " " + pad(fit(k.value, 15), 15), SEC0, false)
                    .add(" " + tagText(k.status), tagTok(k.status)).noPress());
        }
        c.add(new TermView.Row().noPress());
        for (Check k : checks) {
            if (k.fix == null) continue;
            String label = k.fix.equals("bton") ? "Fix: turn Bluetooth on"
                    : k.fix.equals("btperm") ? "Fix: allow Bluetooth"
                    : k.fix.equals("btpick") ? "Fix: pick your TNC"
                    : k.fix.equals("battery") ? "Fix: battery unrestricted"
                    : k.fix.equals("notif") ? "Fix: allow notifications"
                    : k.fix.equals("usb") ? "Fix: allow USB access for PTT"
                    : k.fix.equals("loc") ? "Fix: allow location (GPS)" : "Fix: allow audio";
            final String act = k.fix;
            c.add(button(label, HOT, () -> action(act)));
        }
        c.add(button(PacketMonitor.get().isRunning() ? "Stop monitor" : "Start monitor", HOT, this::toggleMonitor));
        c.add(new TermView.Row().noPress());
        frame(rows, c);
    }

    // ---------------------------------------------------------------- theme picker

    private void buildThemes(List<TermView.Row> rows, List<TermView.Img> imgs) {
        pageHeader(rows, imgs, "COLOR THEME", "Pick a look. Default: dark orange");
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row());
        for (final HrlTheme t : HrlTheme.ALL) {
            boolean cur = t.name.equals(theme.name);
            TermView.Row r = new TermView.Row().add(cur ? "[x] " : "[ ] ", cur ? HOT : SEC0)
                    .addRgb("█", t.color(LOGO0)).addRgb("█", t.color(LOGO2)).addRgb("█", t.color(LOGO4))
                    .add(" " + t.name.toUpperCase(Locale.US), cur ? HOT : SEC0, cur);
            r.tap = col -> setTheme(t);
            r.pressTok = SEC0;
            c.add(r);
            TermView.Row n = new TermView.Row().add("        " + t.note, SUB, false);
            n.tap = col -> setTheme(t);
            n.pressTok = SEC0;
            c.add(n);
        }
        c.add(new TermView.Row());
        frame(rows, c);
    }

    private void setTheme(HrlTheme t) {
        theme = t;
        prefs.edit().putString(KEY_THEME, t.name).apply();
        render(false);
        showMessage("Theme: " + t.name, HOT);
    }

    // ================================================================ boot: splash + BIOS check

    private void startBoot() {
        booting = true;
        bootPhase = 0;
        List<TermView.Row> rows = new ArrayList<>();
        for (int i = 0; i < 24; i++) rows.add(skipRow());
        List<TermView.Img> imgs = new ArrayList<>();
        splashImg = new TermView.Img(Logos.logo(theme), 1, 5, COLS - 2, 13);
        splashImg.reveal = 0f;
        imgs.add(splashImg);
        body.setTheme(theme, crt);
        body.setContent(rows, imgs);
        renderFooter();

        biosText.clear();
        biosTag.clear();
        biosTagTok.clear();
        addBios("  POCKETPACKET  BIOS v" + versionName() + "  (c) Bub's Garage", null, 0);
        addBios("", null, 0);
        for (Check k : runChecks()) {
            addBios("  " + dots(k.label, 17) + " " + pad(fit(k.value, 16), 16), tagText(k.status), tagTok(k.status));
        }
        addBios("", null, 0);
        addBios("  Loading PocketPacket...", null, 0);
        typed = 0;
        handler.postDelayed(bootTick, 70);
    }

    private void addBios(String text, String tag, int tok) {
        biosText.add(text);
        biosTag.add(tag);
        biosTagTok.add(tok);
    }

    private TermView.Row skipRow() {
        TermView.Row r = new TermView.Row();
        r.tap = col -> finishBoot();
        r.noPress();
        return r;
    }

    private final Runnable bootTick = new Runnable() {
        @Override
        public void run() {
            if (!booting) return;
            switch (bootPhase) {
                case 0: // logo wipes in, one row at a time
                    splashImg.reveal = Math.min(1f, splashImg.reveal + 1f / 13f);
                    body.invalidate();
                    if (splashImg.reveal < 1f) {
                        handler.postDelayed(this, 70);
                    } else {
                        bootPhase = 1;
                        handler.postDelayed(this, 1000);
                    }
                    break;
                case 1: // BIOS text types in
                    typed += 8;
                    int total = 0;
                    for (String t : biosText) total += t.length();
                    drawBios();
                    if (typed < total + 8) {
                        handler.postDelayed(this, 25);
                    } else {
                        bootPhase = 2;
                        handler.postDelayed(this, 900);
                    }
                    break;
                default:
                    finishBoot();
                    break;
            }
        }
    };

    private void drawBios() {
        List<TermView.Row> rows = new ArrayList<>();
        rows.add(skipRow());
        int left = typed;
        for (int i = 0; i < biosText.size(); i++) {
            String t = biosText.get(i);
            TermView.Row r = skipRow();
            if (left <= 0) {
                rows.add(r);
                continue;
            }
            int n = Math.min(t.length(), left);
            r.add(t.substring(0, n), SEC0);
            left -= t.length();
            if (left >= 0 && biosTag.get(i) != null) r.add(biosTag.get(i), biosTagTok.get(i));
            rows.add(r);
        }
        while (rows.size() < 24) rows.add(skipRow());
        body.setContent(rows, null);
    }

    private void finishBoot() {
        if (!booting) return;
        booting = false;
        handler.removeCallbacks(bootTick);
        screen = needsSetup() ? "setup" : "main";
        stack.clear();
        render(true);
    }

    // ================================================================ actions

    private void toggleMonitor() {
        if (PacketMonitor.get().isRunning()) {
            MonitorService.stop(this);
            showMessage("Monitor stopped", DIM);
            handler.postDelayed(() -> render(false), 300);
        } else {
            startWithPermission();
        }
    }

    private void startWithPermission() {
        List<String> need = new ArrayList<>();
        if (btLink()) {
            if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (need.isEmpty()) beginMonitor();
        else requestPermissions(need.toArray(new String[0]), REQ_START);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_START) {
            if (btLink()) {
                if (btPermitted()) beginMonitor();
                else {
                    PacketMonitor.get().cancelPending();
                    showMessage("PocketPacket needs Bluetooth permission to reach the TNC", ALERT);
                }
            } else if (mic) beginMonitor();
            else {
                PacketMonitor.get().cancelPending();
                showMessage("PocketPacket needs audio permission to hear the radio through the DigiRig", ALERT);
            }
        }
        if (requestCode == REQ_BTSCAN && btScanPermitted()) startBleScan();
        if (requestCode == REQ_LOC) {
            applyAprsSettings();
            if (locationOk()) {
                if (PacketMonitor.get().isRunning()) MonitorService.start(this);   // add GPS to the service
                if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
                    showMessage("Location allowed: GPS beacons on", HOT);
                else
                    showMessage("Approximate location only: beacons can be a mile or more off. Allow Precise for GPS", ALERT);
            } else {
                showMessage("No location: set a fixed position (APRS 5) to beacon", ALERT);
            }
        }
        if (requestCode == REQ_FIND) {
            if (locationOk()) locate();
            else showMessage("No location permission. Type your grid square instead", ALERT);
        }
        if (requestCode == REQ_BT && screen.equals("btpick")) render(false);
        render(false);
    }

    private boolean claiming;          // waiting for another HRL app to let go of the radio

    private void beginMonitor() {
        if (!btLink() || prefs.getString(KEY_BTADDR, "").isEmpty() || PacketMonitor.get().isRunning()) {
            beginMonitorNow();
            return;
        }
        if (claiming) return;
        claiming = true;
        showMessage("Getting the radio ...", HOT);
        RadioHandoff.claim(this, prefs.getString(KEY_BTADDR, ""), prefs.getString(KEY_BTNAME, ""), () -> {
            claiming = false;
            if (!isFinishing() && !isDestroyed()) beginMonitorNow();
        }, why -> {
            claiming = false;
            PacketMonitor.get().cancelPending();
            showMessage(why == null ? "Not connected" : why, why == null ? DIM : ALERT);
            render(false);
        });
    }

    private void beginMonitorNow() {
        applyRadioSettings();
        try {
            MonitorService.start(this);
        } catch (IllegalStateException e) {       // the app went to the background while we waited for the radio
            PacketMonitor.get().cancelPending();
            showMessage("Open PocketPacket and start the monitor again", ALERT);
            return;
        }
        if (btLink()) {
            String n = prefs.getString(KEY_BTNAME, "");
            showMessage(n.isEmpty() ? "Pick your Bluetooth TNC first (RADIO 9)" : "Connecting to " + n + " ...",
                    n.isEmpty() ? ALERT : HOT);
            handler.postDelayed(() -> render(false), 400);
            return;
        }
        showMessage(PacketMonitor.findUsbInput(this) != null ? "Monitor starting"
                : "Monitor starting. No DigiRig found, using the phone mic",
                PacketMonitor.findUsbInput(this) != null ? HOT : ALERT);
        handler.postDelayed(() -> render(false), 400);
    }

    private void toggleMine() {
        boolean on = !prefs.getBoolean(KEY_MINE, false);
        prefs.edit().putBoolean(KEY_MINE, on).apply();
        render(false);
        if (on && call().isEmpty()) showMessage("Set your callsign first (CONFIG 1)", ALERT);
        else showMessage(on ? "Log shows only " + call() : "Log shows everything", HOT);
        if (screen.equals("log")) scrollToBottom();
    }

    private void toggleCrt() {
        crt = !crt;
        prefs.edit().putBoolean(KEY_CRT, crt).apply();
        render(false);
    }

    private void editCallsign() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.BLACK);
        int p = dp(8);
        box.setPadding(p, p, p, p);

        TermView top = new TermView(this, regular, bold);
        List<TermView.Row> tr = new ArrayList<>();
        tr.add(new TermView.Row().add("╭─ MY CALLSIGN " + rep('─', COLS - 16) + "╮", SEC0));
        String info = "Your callsign, for example N0CALL. Frames to or from any of its SSIDs "
                + "(your node, BBS, chat) are highlighted in the log. Leave blank for none.";
        for (String w : wrap(info, COLS - 4)) {
            tr.add(new TermView.Row().add("│ ", SEC0).add(pad(w, COLS - 4), SEC0, false).add(" │", SEC0));
        }
        tr.add(new TermView.Row().add("╰" + rep('─', COLS - 2) + "╯", SEC0));
        top.setTheme(theme, false);
        top.setContent(tr, null);
        box.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText edit = new EditText(this);
        edit.setTypeface(bold);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        edit.setTextColor(theme.color(HOT));
        edit.setHintTextColor(theme.color(DIM));
        edit.setHint("N0CALL");
        edit.setSingleLine(true);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setFilters(new InputFilter[]{new InputFilter.AllCaps(), new InputFilter.LengthFilter(9)});
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.BLACK);
        bg.setStroke(dp(2), theme.color(SEC0));
        edit.setBackground(bg);
        edit.setPadding(dp(12), dp(10), dp(12), dp(10));
        edit.setText(call());
        edit.setSelection(edit.getText().length());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), dp(10), dp(4), dp(10));
        box.addView(edit, lp);

        TermView buttons = new TermView(this, regular, bold);
        List<TermView.Row> br = new ArrayList<>();
        TermView.Row save = new TermView.Row().add(" ► ", HOT).add("[ SAVE ]", HOT);
        save.tap = c -> {
            String v = edit.getText().toString().trim().toUpperCase(Locale.US);
            if (!v.isEmpty() && !v.matches("[A-Z0-9]{1,6}(-[0-9]{1,2})?")) {
                showMessage("Use a callsign like N0CALL or N0CALL-7", ALERT);
                return;
            }
            prefs.edit().putString(KEY_CALL, v).apply();
            applyAprsSettings();
            d.dismiss();
            render(false);
            showMessage(v.isEmpty() ? "No callsign set" : "Highlighting " + v + " in the log", HOT);
        };
        TermView.Row clear = new TermView.Row().add(" ► ", HOT).add("[ CLEAR ]", SEC0);
        clear.tap = c -> edit.setText("");
        TermView.Row cancel = new TermView.Row().add(" ► ", HOT).add("[ CANCEL ]", DIM);
        cancel.tap = c -> d.dismiss();
        br.add(save);
        br.add(clear);
        br.add(cancel);
        buttons.setTheme(theme, false);
        buttons.setContent(br, null);
        box.addView(buttons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        d.show();
        edit.requestFocus();
    }

    private boolean batteryOk() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void fixBattery() {
        if (batteryOk()) {
            showMessage("Already unrestricted", HOT);
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                showMessage("Open Android Settings, Apps, PocketPacket, Battery", ALERT);
            }
        }
    }

    private boolean notificationsOn() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        return nm != null && nm.areNotificationsEnabled();
    }

    private void fixNotifications() {
        if (notificationsOn()) {
            showMessage("Notifications are already allowed", HOT);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
                && shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return;
        }
        try {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(i);
        } catch (Exception e) {
            showMessage("Open Android Settings, Apps, PocketPacket, Notifications", ALERT);
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            showMessage(url, HOT);
        }
    }

    // ================================================================ updates

    /** Newest version on GitHub if it's newer than this one, else "". */
    private String updateVersion() {
        String v = prefs.getString(KEY_UPD_VER, "");
        return !v.isEmpty() && UpdateCheck.isNewer(v, versionName()) ? v : "";
    }

    /** Asks GitHub in the background. Manual checks report every result; daily ones stay quiet unless there's news. */
    private void checkForUpdates(boolean manual) {
        if (updChecking) return;
        updChecking = true;
        if (manual) { showMessage("Checking GitHub for updates…", HOT); render(false); }
        final String ua = "PocketPacket/" + versionName() + " (Android)";
        new Thread(() -> {
            UpdateCheck.Release r = null;
            String err = null;
            try {
                r = UpdateCheck.fetchLatest(REPO, ua);
            } catch (Exception e) {
                err = e.getMessage() == null ? "no internet?" : e.getMessage();
            }
            final UpdateCheck.Release rel = r;
            final String error = err;
            runOnUiThread(() -> {
                updChecking = false;
                if (isFinishing() || isDestroyed()) return;
                if (rel != null) {
                    boolean wasNew = !updateVersion().equals(rel.version) || updateVersion().isEmpty();
                    prefs.edit().putLong(KEY_UPD_LAST, System.currentTimeMillis())
                            .putString(KEY_UPD_VER, rel.version).putString(KEY_UPD_APK, rel.apkUrl)
                            .putString(KEY_UPD_PAGE, rel.page).putString(KEY_UPD_NOTES, rel.notes).apply();
                    if (!updateVersion().isEmpty()) {
                        if (manual || wasNew) showMessage("PocketPacket v" + rel.version + " is out: CONFIG 8", ALERT);
                        if (manual && !screen.equals("update")) { go("update"); return; }
                    } else if (manual) {
                        showMessage("You're up to date (v" + versionName() + ")", HOT);
                    }
                } else if (manual) {
                    showMessage("Couldn't check: " + error, ALERT);
                }
                if (!booting) render(false);
            });
        }, "update-check").start();
    }

    /** Download / progress / install rows for the update page. */
    private void addDownloadRows(List<TermView.Row> c, String v, String apk) {
        boolean same = v.equals(dlVer);
        if (dlState == DL_RUNNING && same) {
            int pct = dlTotal > 0 ? (int) Math.min(100, dlDone * 100 / dlTotal) : -1;
            c.add(new TermView.Row().add("Downloading v" + v + "  ", SEC0)
                    .add(pct >= 0 ? pct + "%" : UpdateDownload.size(dlDone), HOT, true).noPress());
            int bw = W - 2, fill = pct >= 0 ? pct * bw / 100 : 0;
            c.add(new TermView.Row().add(rep('█', fill), HOT).add(rep('─', bw - fill), DIM).noPress());
            if (dlTotal > 0) c.add(new TermView.Row()
                    .add(UpdateDownload.size(dlDone) + " of " + UpdateDownload.size(dlTotal), SUB).noPress());
            c.add(new TermView.Row().noPress());
            c.add(button("Cancel download", DIM, () -> {
                if (dlCancel != null) dlCancel.set(true);
            }));
        } else if (dlState == DL_READY && same) {
            c.add(button("Install v" + v, HOT, this::installUpdate));
        } else {
            boolean failed = dlState == DL_FAILED && same;
            if (failed) {
                addWrapped(c, "Download failed: " + dlError, "! ", ALERT, ALERT, true);
                c.add(new TermView.Row().noPress());
            }
            c.add(button((failed ? "Try again: " : "") + "Download & install v" + v, HOT,
                    () -> startUpdateDownload(v, apk)));
            if (failed) c.add(button("Download in the browser instead", SEC0, () -> {
                showMessage("When it's downloaded, open it and tap Update", HOT);
                openUrl(prefs.getString(KEY_UPD_APK, apk));
            }));
        }
    }

    private void clearUpdateFiles() {
        File[] old = UpdateProvider.dir(this).listFiles();
        if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    /** Downloads the update APK into the app's own storage, then opens Android's installer. */
    private void startUpdateDownload(String ver, String url) {
        if (dlState == DL_RUNNING) return;
        clearUpdateFiles();
        File dir = UpdateProvider.dir(this);
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        final File dest = new File(dir, "PocketPacket-" + ver + ".apk");
        final AtomicBoolean cancel = new AtomicBoolean(false);
        dlVer = ver;
        dlDone = 0;
        dlTotal = -1;
        dlError = "";
        dlFile = dest;
        dlCancel = cancel;
        dlState = DL_RUNNING;
        showMessage("Downloading PocketPacket v" + ver + "…", HOT);
        render(false);
        final String ua = "PocketPacket/" + versionName() + " (Android)";
        new Thread(() -> {
            String err = null;
            try {
                // Ask GitHub again first: the saved link goes stale if the release's file is renamed.
                String link = url;
                try {
                    UpdateCheck.Release r = UpdateCheck.fetchLatest(REPO, ua);
                    if (r.version.equals(ver) && !r.apkUrl.isEmpty()) {
                        link = r.apkUrl;
                        final String fresh = link;
                        runOnUiThread(() -> prefs.edit().putString(KEY_UPD_APK, fresh).apply());
                    }
                } catch (IOException ignored) {
                    // carry on with the saved link
                }
                UpdateDownload.download(link, dest, ua, (done, total) -> runOnUiThread(() -> {
                    if (dlCancel != cancel) return;
                    dlDone = done;
                    dlTotal = total;
                    long now = System.currentTimeMillis();
                    if (screen.equals("update") && now - dlLastDraw > 250) {
                        dlLastDraw = now;
                        render(false);
                    }
                }), cancel);
                err = checkApk(dest);
            } catch (IOException e) {
                err = e.getMessage() == null ? "no internet?" : e.getMessage();
            }
            final String error = err;
            runOnUiThread(() -> {
                if (dlCancel != cancel) return;
                if (cancel.get()) {
                    dlState = DL_IDLE;
                    //noinspection ResultOfMethodCallIgnored
                    dest.delete();
                    showMessage("Download cancelled", DIM);
                } else if (error != null) {
                    dlState = DL_FAILED;
                    dlError = error;
                    //noinspection ResultOfMethodCallIgnored
                    dest.delete();
                    showMessage("Update download failed", ALERT);
                } else {
                    dlState = DL_READY;
                    installUpdate();
                }
                if (!isFinishing() && !booting) render(false);
            });
        }, "update-download").start();
    }

    /** Makes sure the download really is a newer PocketPacket before offering it. Returns a problem, or null. */
    private String checkApk(File f) {
        PackageInfo pi = getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
        if (pi == null) return "the file isn't a working app";
        if (!getPackageName().equals(pi.packageName)) return "the file isn't PocketPacket";
        String v = pi.versionName == null ? "" : pi.versionName;
        if (!UpdateCheck.isNewer(v, versionName())) return "the file (v" + v + ") isn't newer than this one";
        return null;
    }

    /** Hands the downloaded APK to Android's installer, asking for install permission first if needed. */
    private void installUpdate() {
        if (dlFile == null || !dlFile.exists()) {
            dlState = DL_IDLE;
            showMessage("The download is gone. Download it again.", ALERT);
            render(false);
            return;
        }
        if (!getPackageManager().canRequestPackageInstalls()) {
            installPending = true;
            showMessage("Turn on Allow from this source, then come back", ALERT);
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                showMessage("Allow PocketPacket to install apps in Android Settings", ALERT);
            }
            return;
        }
        installPending = false;
        try {
            Uri uri = UpdateProvider.uriFor(this, dlFile);
            Intent i = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, UpdateProvider.MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            showMessage("Tap Update to install v" + dlVer, HOT);
            startActivity(i);
        } catch (Exception e) {
            dlState = DL_FAILED;
            dlError = "couldn't open Android's installer";
            render(false);
        }
    }

    private void buildUpdate(List<TermView.Row> rows, List<TermView.Img> imgs) {
        String v = updateVersion();
        pageHeader(rows, imgs, "UPDATE", v.isEmpty() ? "You have the newest version"
                : "v" + v + " is out · you have v" + versionName());
        List<TermView.Row> c = new ArrayList<>();
        c.add(new TermView.Row().noPress());
        if (v.isEmpty()) {
            c.add(new TermView.Row().add("PocketPacket v" + versionName() + " is the latest release.", SEC0).noPress());
            c.add(new TermView.Row().noPress());
            c.add(button("Check again", HOT, () -> checkForUpdates(true)));
        } else {
            final String apk = prefs.getString(KEY_UPD_APK, ""), page = prefs.getString(KEY_UPD_PAGE, "");
            if (!apk.isEmpty()) addDownloadRows(c, v, apk);
            c.add(button("Release page on GitHub", SEC0, () -> openUrl(page.isEmpty()
                    ? "https://github.com/" + REPO + "/releases/latest" : page)));
            final String ver = v;
            c.add(button("Not now", DIM, () -> {
                prefs.edit().putString(KEY_UPD_SKIP, ver).apply();
                onBackPressed();
            }));
            c.add(new TermView.Row().noPress());
            addWrapped(c, "Your settings, stations and mail stay put: the new version installs over this one.",
                    "· ", HOT, SUB, false);
            addWrapped(c, "The first time, Android asks you to allow PocketPacket to install apps. Turn on "
                    + "Allow from this source, then come back.", "· ", HOT, SUB, false);
            String notes = prefs.getString(KEY_UPD_NOTES, "");
            if (!notes.isEmpty()) {
                c.add(new TermView.Row().noPress());
                c.add(new TermView.Row().add("WHAT'S NEW", HOT, true).noPress());
                for (String l : notes.split("\n")) {
                    l = l.replace("**", "").replace("`", "").trim();
                    if (l.isEmpty()) continue;
                    if (l.startsWith("#")) c.add(new TermView.Row().add(fit(l.replaceAll("^#+\\s*", ""), W), SUB, true).noPress());
                    else if (l.startsWith("- ") || l.startsWith("* ")) addWrapped(c, l.substring(2), "· ", HOT, SEC0, false);
                    else for (String w : wrap(l, W)) c.add(new TermView.Row().add(w, SEC0).noPress());
                }
            }
        }
        c.add(new TermView.Row().noPress());
        for (TermView.Row r : c) if (r.tap == null) r.noPress();
        frame(rows, c);
    }

    // ================================================================ small helpers

    private String versionName() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v == null ? "?" : v;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private static String utcClock() {
        SimpleDateFormat f = new SimpleDateFormat("'UTC' HH:mm:ss  EEE MMM dd", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date()).toUpperCase(Locale.US);
    }

    private static String localClock() {
        return new SimpleDateFormat("h:mm a z", Locale.US).format(new Date());
    }

    /** 10-cell meter: █ filled, ░ empty, like Go Bag Command. */
    private static String bar(int percent) {
        int n = Math.max(0, Math.min(10, (percent + 5) / 10));
        return rep('█', n) + rep('░', 10 - n);
    }

    private static String spaces(int n) {
        return rep(' ', n);
    }

    private static String rep(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    private static String fit(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n);
    }

    private static String pad(String s, int n) {
        StringBuilder sb = new StringBuilder(fit(s, n));
        while (sb.length() < n) sb.append(' ');
        return sb.toString();
    }

    private static TermView.Row indent(int n) {
        return new TermView.Row().add(spaces(n), SEC0);
    }

    private static TermView.Row center(String text, int tok, boolean bold) {
        String t = fit(text, COLS);
        return new TermView.Row().add(spaces(Math.max(0, (COLS - t.length()) / 2)), tok).add(t, tok, bold);
    }

    private static TermView.Row label(String name) {
        return new TermView.Row().add(pad(name, 10), SEC0);
    }

    /** Rounded STATUS-style panel without a section letter. */
    private static void panel(List<TermView.Row> rows, String title, int sec, List<TermView.Row> content) {
        rows.add(new TermView.Row().add("╭─ " + title + " " + rep('─', COLS - title.length() - 5) + "╮", sec));
        for (TermView.Row c : content) {
            TermView.Row r = new TermView.Row().add("│ ", sec);
            r.spans.addAll(c.spans);
            r.add(spaces(Math.max(0, COLS - 3 - c.length())), sec).add("│", sec);
            r.noPress();
            rows.add(r);
        }
        rows.add(new TermView.Row().add("╰" + rep('─', COLS - 2) + "╯", sec));
    }

    private void section(List<TermView.Row> rows, int sec, char letter, String title, List<TermView.Row> items) {
        section(rows, sec, letter, title, items, false, "");
    }

    /**
     * Rounded menu section: ╭─ [M] MONITOR ─── ▾ ─╮ with item rows. Tapping the title folds it up or opens it, and
     * that's remembered. folded is how it starts out; note shows on a folded one, for what you'd otherwise miss.
     */
    private void section(List<TermView.Row> rows, int sec, char letter, String title, List<TermView.Row> items,
                         boolean folded, String note) {
        final String key = KEY_FOLD + letter;
        final boolean shut = prefs.getBoolean(key, folded);
        String head = "╭─ [" + letter + "] " + title + " ";
        String nt = shut && !note.isEmpty() ? " " + note + " " : "";
        String mark = shut ? " open ▸ " : " ▾ ";
        TermView.Row top = new TermView.Row().add("╭─ [", sec).add(String.valueOf(letter), HOT)
                .add("] " + title + " " + rep('─', COLS - head.length() - nt.length() - mark.length() - 2), sec)
                .add(nt, ALERT).add(mark, shut ? HOT : SUB).add("─╮", sec);
        TermView.Row end = new TermView.Row().add("╰" + rep('─', COLS - 2) + "╯", sec);
        top.tap = c -> {
            prefs.edit().putBoolean(key, !shut).apply();
            render(false);
        };
        top.pressTok = sec;
        rows.add(top);
        if (shut) {
            end.tap = top.tap;                          // a folded section is two lines tall to tap on
            end.pressTok = sec;
        } else {
            rows.addAll(items);
        }
        rows.add(end);
    }

    /** "│   [n] Name ........ TAG │" — tag right-aligned, whole row inverse while pressed. */
    private static TermView.Row item(int sec, int n, String name, int nameTok, String tag, int tagTok,
                                     TermView.Tap tap) {
        return item(sec, String.valueOf(n), name, nameTok, tag, tagTok, tap);
    }

    private static TermView.Row item(int sec, String key, String name, int nameTok, String tag, int tagTok,
                                     TermView.Tap tap) {
        int inner = COLS - 2;
        String right = (tag == null || tag.isEmpty()) ? " " : " " + tag + " ";
        String nm = "] " + name;
        int used = 4 + 1 + nm.length() + right.length();
        TermView.Row r = new TermView.Row().add("│", sec)
                .add("   [", nameTok, false)
                .add(key, HOT)
                .add(nm + spaces(Math.max(0, inner - used)), nameTok, false)
                .add(right, tagTok)
                .add("│", sec);
        r.tap = tap;
        r.pressFrom = 1;
        r.pressTo = COLS - 1;
        r.pressTok = sec;
        return r;
    }

    static List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (word.isEmpty()) continue;
            while (word.length() > width) {           // hard-break very long words
                if (line.length() > 0) {
                    out.add(line.toString());
                    line.setLength(0);
                }
                out.add(word.substring(0, width));
                word = word.substring(width);
            }
            if (line.length() == 0) line.append(word);
            else if (line.length() + 1 + word.length() <= width) line.append(' ').append(word);
            else {
                out.add(line.toString());
                line.setLength(0);
                line.append(word);
            }
        }
        if (line.length() > 0 || out.isEmpty()) out.add(line.toString());
        return out;
    }
}
