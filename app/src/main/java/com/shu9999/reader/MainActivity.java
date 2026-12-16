package com.shu9999.reader;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.Properties;

public final class MainActivity extends Activity {
    private static final String HOME_URL = "https://shu9999.com/";
    private static final String PREFS = "shu_page";
    private static final int REQUEST_STORAGE = 4107;
    private static final int PAGE_BYTES = 32768;
    private static final int MAX_CHAPTERS = 20000;
    private static final int MAX_CONCURRENT_DOWNLOADS = 3;

    private static final int INK = Color.rgb(30, 47, 51);
    private static final int MUTED = Color.rgb(113, 125, 123);
    private static final int PAPER = Color.rgb(247, 246, 242);
    private static final int GOLD = Color.rgb(221, 177, 102);
    private static final int GREEN = Color.rgb(33, 70, 68);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object outputLock = new Object();
    private SharedPreferences preferences;

    private FrameLayout root;
    private FrameLayout browserFrame;
    private ScrubbableWebView browser;
    private WebView crawler;
    private ScrollbarScrubberView browserRail;
    private ScrollbarScrubberView readerRail;
    private ScrubbableScrollView readerScroll;
    private ProgressBar progressBar;
    private TextView sourceLabel;
    private TextView statusText;
    private TextView downloadLabel;
    private TextView readerTitle;
    private TextView readerSourceLabel;
    private TextView readerWebButton;
    private TextView readerToolsToggle;
    private LinearLayout readerTools;
    private String activeSourceName = "AU文学";
    private boolean readerToolsExpanded;
    private TextView readerBody;
    private TextView readerPageInfo;
    private TextView readerPrevious;
    private TextView readerNext;
    private TextView readerBookmark;
    private LinearLayout readerPanel;

    private volatile String crawlerUrl = "";
    private volatile boolean downloading;
    private volatile boolean catalogReceived;
    private volatile boolean sourceDiscoveryDone;
    private volatile boolean writerReady;
    private volatile int downloadGeneration;
    private boolean stopRequested;
    private boolean pauseRequested;
    private String pendingDownloadUrl;
    private DownloadResume pendingDownloadResume;
    private DownloadCheckpointStore checkpointStore;
    private Properties checkpointManifest;
    private String checkpointBookKey = "";
    private String entryBookKey = "";
    private DownloadResume activeDownloadResume;
    private String currentBookTitle = "小说";
    private String currentBookAuthor = "未知作者";
    private String currentBookIntro = "";
    private String selectedSourceName = "";
    private String outputName = "";
    private int totalChapters;
    private int completedChapters;
    private int failedChapters;
    private int fontSize = 20;
    private int readerTheme = 0;
    private OutputStream outputStream;
    private Uri outputUri;
    private File outputFile;

    private String remoteReaderTitle = "";
    private String remoteReaderText = "";
    private String remoteReaderUrl = "";
    private String remotePreviousUrl = "";
    private String remoteNextUrl = "";
    private String pendingRemoteNavigationUrl = "";
    private int remoteReaderExtractionGeneration;
    private int remoteNavigationRequestId;
    private boolean remoteReaderNavigationPending;
    private BookFile localBook;
    private ArrayList<Long> localPageStarts = new ArrayList<>();
    private int localPageIndex;
    private boolean localHasNext;
    private long currentLocalPageBytes;
    private boolean showingLocalBook;
    private boolean showingRemoteReader;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        preferences = getSharedPreferences(PREFS, MODE_PRIVATE);
        fontSize = preferences.getInt("reader_font", 20);
        readerTheme = preferences.getInt("reader_theme", 0);
        getWindow().setStatusBarColor(Color.rgb(20, 36, 42));
        getWindow().setNavigationBarColor(Color.rgb(20, 36, 42));
        buildInterface();
        configureBrowser();
        configureCrawler();

        String lastUrl = preferences.getString("last_url", "");
        browser.loadUrl(isSiteUrl(lastUrl) ? lastUrl : HOME_URL);
    }

    private void buildInterface() {
        root = new FrameLayout(this);
        root.setBackgroundColor(PAPER);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(PAPER);
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        page.addView(makeHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setIndeterminate(false);
        if (Build.VERSION.SDK_INT >= 21) {
            progressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(GOLD));
            progressBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(231, 229, 222)));
        }
        page.addView(progressBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        browserFrame = new FrameLayout(this);
        browserFrame.setBackgroundColor(PAPER);
        page.addView(browserFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        browser = new ScrubbableWebView(this);
        configureNativeScrollbar(browser);
        browserFrame.addView(browser, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        browserRail = new ScrollbarScrubberView(this);
        browserRail.setVisibility(View.GONE);
        FrameLayout.LayoutParams browserRailLp = new FrameLayout.LayoutParams(dp(22),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        browserFrame.addView(browserRail, browserRailLp);
        browserRail.setTarget(browser);

        page.addView(makeBottomBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        readerPanel = makeReaderPanel();
        readerPanel.setVisibility(View.GONE);
        root.addView(readerPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    private View makeHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(7), dp(12), dp(7));
        header.setBackgroundColor(Color.rgb(20, 36, 42));

        TextView mark = new TextView(this);
        mark.setText("书");
        mark.setTextColor(INK);
        mark.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        mark.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(rounded(GOLD, 15, Color.TRANSPARENT, 0));
        header.addView(mark, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setPadding(dp(10), 0, 0, 0);
        TextView name = text("书页", 18, Color.WHITE, true);
        sourceLabel = text("AU文学 · shu9999.com", 11, Color.rgb(177, 192, 186), false);
        sourceLabel.setSingleLine(true);
        sourceLabel.setEllipsize(TextUtils.TruncateAt.END);
        brand.addView(name);
        brand.addView(sourceLabel);
        header.addView(brand, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        View shelf = makeActionButton(ActionIconView.SHELF, "书架", false, true);
        shelf.setContentDescription("打开书架和书签");
        shelf.setOnClickListener(v -> showShelf());
        header.addView(shelf, new LinearLayout.LayoutParams(dp(48), dp(48)));

        View refresh = makeActionButton(ActionIconView.REFRESH, "刷新", false, true);
        refresh.setContentDescription("刷新网页");
        refresh.setOnClickListener(v -> {
            if (browser != null) browser.reload();
        });
        LinearLayout.LayoutParams refreshLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        refreshLp.leftMargin = dp(6);
        header.addView(refresh, refreshLp);
        return header;
    }

    private View makeBottomBar() {
        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.setPadding(dp(12), dp(6), dp(12), dp(10));
        dock.setBackgroundColor(Color.rgb(20, 36, 42));

        statusText = text("打开一本小说后，可阅读、收藏或下载整本", 11, Color.rgb(188, 199, 194), false);
        statusText.setSingleLine(true);
        statusText.setEllipsize(TextUtils.TruncateAt.END);
        statusText.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(22));
        statusLp.leftMargin = dp(4);
        dock.addView(statusText, statusLp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60));
        buttonsLp.topMargin = dp(4);
        dock.addView(buttons, buttonsLp);

        View home = makeActionButton(ActionIconView.HOME, "回首页", false, false);
        home.setContentDescription("一键回到网站首页");
        home.setOnClickListener(v -> {
            hideReader();
            browser.loadUrl(HOME_URL);
        });
        buttons.addView(home, new LinearLayout.LayoutParams(0, dp(58), 1f));

        View read = makeActionButton(ActionIconView.READ, "阅读模式", false, false);
        read.setContentDescription("打开纯净阅读模式");
        read.setOnClickListener(v -> showReaderFromPage());
        LinearLayout.LayoutParams readLp = new LinearLayout.LayoutParams(0, dp(58), 1f);
        readLp.leftMargin = dp(7);
        buttons.addView(read, readLp);

        LinearLayout download = makeActionButton(ActionIconView.DOWNLOAD, "下载整本", true, false);
        downloadLabel = (TextView) download.getChildAt(1);
        download.setContentDescription("下载当前小说");
        download.setOnClickListener(v -> {
            if (downloading) requestPauseDownload(); else requestDownload();
        });
        LinearLayout.LayoutParams downloadLp = new LinearLayout.LayoutParams(0, dp(58), 1f);
        downloadLp.leftMargin = dp(7);
        buttons.addView(download, downloadLp);
        return dock;
    }

    private LinearLayout makeActionButton(int icon, String label, boolean primary, boolean compact) {
        LinearLayout button = new LinearLayout(this);
        button.setOrientation(LinearLayout.VERTICAL);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(6), 0, dp(6), 0);
        button.setBaselineAligned(false);
        button.setBackground(rounded(primary ? GOLD : Color.rgb(37, 57, 61), 15,
                primary ? GOLD : Color.rgb(65, 86, 88), 1));
        int iconSize = dp(compact ? 20 : 22);
        button.addView(new ActionIconView(this, icon, primary ? INK : Color.rgb(229, 234, 229)),
                new LinearLayout.LayoutParams(iconSize, iconSize));
        TextView title = text(label, compact ? 10 : 12, primary ? INK : Color.rgb(238, 239, 232), true);
        title.setIncludeFontPadding(false);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(3);
        button.addView(title, titleLp);
        return button;
    }

    private LinearLayout makeReaderPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(0, dp(8), 0, dp(12));

        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(dp(16), dp(2), dp(12), dp(9));
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(0, 0, dp(10), 0);
        readerSourceLabel = text("AU文学", 11, MUTED, false);
        readerSourceLabel.setSingleLine(true);
        readerSourceLabel.setEllipsize(TextUtils.TruncateAt.END);
        heading.addView(readerSourceLabel);
        readerTitle = text("阅读模式", 16, INK, true);
        readerTitle.setSingleLine(true);
        readerTitle.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        readerTitle.setMarqueeRepeatLimit(-1);
        readerTitle.setSelected(true);
        heading.addView(readerTitle);
        controls.addView(heading, new LinearLayout.LayoutParams(0, dp(48), 1f));
        readerWebButton = readerControl("网页");
        readerWebButton.setContentDescription("返回网页模式");
        readerWebButton.setOnClickListener(v -> hideReader());
        controls.addView(readerWebButton, new LinearLayout.LayoutParams(dp(58), dp(44)));
        readerTools = new LinearLayout(this);
        readerTools.setOrientation(LinearLayout.HORIZONTAL);
        readerTools.setGravity(Gravity.CENTER_VERTICAL);
        readerTools.setPadding(dp(2), 0, dp(2), 0);
        TextView smaller = readerControl("A−");
        smaller.setContentDescription("减小字号");
        smaller.setOnClickListener(v -> changeFont(-1));
        readerTools.addView(smaller, readerToolParams());
        TextView larger = readerControl("A+");
        larger.setContentDescription("增大字号");
        larger.setOnClickListener(v -> changeFont(1));
        readerTools.addView(larger, readerToolParams());
        TextView theme = readerControl("主题");
        theme.setContentDescription("切换日间、夜间和护眼纸色");
        theme.setOnClickListener(v -> cycleReaderTheme());
        readerTools.addView(theme, readerToolParams());
        readerBookmark = readerControl("书签");
        readerBookmark.setOnClickListener(v -> addBookmark());
        readerTools.addView(readerBookmark, readerToolParams());
        controls.addView(readerTools, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        readerToolsToggle = readerControl("工具");
        readerToolsToggle.setContentDescription("展开阅读工具栏");
        readerToolsToggle.setOnClickListener(v -> setReaderToolsExpanded(!readerToolsExpanded));
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(dp(58), dp(44));
        toggleLp.leftMargin = dp(6);
        controls.addView(readerToolsToggle, toggleLp);
        panel.addView(controls);

        FrameLayout readerScrollFrame = new FrameLayout(this);
        readerScroll = new ScrubbableScrollView(this);
        configureNativeScrollbar(readerScroll);
        readerScroll.setPadding(dp(16), 0, dp(12), 0);
        readerScroll.setFillViewport(false);
        readerBody = text("", fontSize, INK, false);
        readerBody.setGravity(Gravity.TOP | Gravity.START);
        readerBody.setPadding(dp(3), dp(12), dp(3), dp(26));
        readerBody.setLineSpacing(dp(5), 1.12f);
        readerBody.setTextIsSelectable(true);
        readerScroll.addView(readerBody, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        readerScrollFrame.addView(readerScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        readerRail = new ScrollbarScrubberView(this);
        FrameLayout.LayoutParams readerRailLp = new FrameLayout.LayoutParams(dp(22),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        readerScrollFrame.addView(readerRail, readerRailLp);
        readerRail.setTarget(readerScroll);
        readerScroll.setOnScrollChangeListener((View view, int x, int y, int oldX, int oldY) -> updateReaderRail());
        setReaderToolsExpanded(false);
        panel.addView(readerScrollFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout pageBar = new LinearLayout(this);
        pageBar.setGravity(Gravity.CENTER_VERTICAL);
        pageBar.setPadding(dp(16), dp(8), dp(16), 0);
        readerPrevious = readerControl("上一页");
        readerPrevious.setOnClickListener(v -> navigateReaderChapter(-1));
        pageBar.addView(readerPrevious, new LinearLayout.LayoutParams(dp(82), dp(40)));
        readerPageInfo = text("网页章节", 11, MUTED, false);
        readerPageInfo.setGravity(Gravity.CENTER);
        pageBar.addView(readerPageInfo, new LinearLayout.LayoutParams(0, dp(40), 1f));
        readerNext = readerControl("下一页");
        readerNext.setOnClickListener(v -> navigateReaderChapter(1));
        pageBar.addView(readerNext, new LinearLayout.LayoutParams(dp(82), dp(40)));
        panel.addView(pageBar);
        applyReaderTheme();
        return panel;
    }

    private void configureBrowser() {
        WebSettings settings = browser.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        if (Build.VERSION.SDK_INT >= 21) settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= 21) CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false);

        browser.setBackgroundColor(PAPER);
        browser.setOnScrollChangeListener((View view, int x, int y, int oldX, int oldY) -> updateBrowserRail());
        browser.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleNavigation(url);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                remoteReaderExtractionGeneration++;
                progressBar.setVisibility(View.VISIBLE);
                progressBar.setIndeterminate(true);
                statusText.setText("正在打开网页…");
                browser.clearScrollPin();
                activeSourceName = SourceName.resolve(url, "", "");
                sourceLabel.setText("shu9999.com".equals(activeSourceName)
                        ? "shu9999.com" : activeSourceName + " · shu9999.com");
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progressBar.setIndeterminate(false);
                progressBar.setProgress(0);
                progressBar.setVisibility(View.INVISIBLE);
                if (isSiteUrl(url)) {
                    preferences.edit().putString("last_url", url).apply();
                    String title = view.getTitle();
                    if (!downloading) statusText.setText(TextUtils.isEmpty(title) ? "网页已打开" : title);
                    updateDownloadButton(url);
                    refreshCurrentSourceLabel();
                    browser.post(() -> updateBrowserRail());
                    browser.postDelayed(() -> updateBrowserRail(), 500);
                    browser.postDelayed(() -> updateBrowserRail(), 1600);
                    if (remoteReaderNavigationPending && !url.equals(remoteReaderUrl)) {
                        showReaderFromPage();
                    }
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    progressBar.setIndeterminate(false);
                    progressBar.setVisibility(View.INVISIBLE);
                    statusText.setText("网页暂时未能加载，检查网络后点右上角刷新");
                    if (remoteReaderNavigationPending) {
                        remoteNavigationRequestId++;
                        remoteReaderNavigationPending = false;
                        pendingRemoteNavigationUrl = "";
                        updateRemoteNavigationControls();
                        readerPageInfo.setText("章节加载失败，可重试");
                    }
                }
            }
        });
        browser.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int value) {
                if (progressBar == null || downloading) return;
                progressBar.setIndeterminate(false);
                progressBar.setVisibility(value >= 100 ? View.INVISIBLE : View.VISIBLE);
                progressBar.setProgress(value);
                if (value >= 100 && browser != null) browser.post(() -> updateBrowserRail());
            }
        });
    }

    private void refreshCurrentSourceLabel() {
        if (browser == null || sourceLabel == null || !isSiteUrl(browser.getUrl())) return;
        final String pageUrl = browser.getUrl();
        browser.evaluateJavascript("(function(){var a=document.querySelector('#header .header-logo h1 a');return a?(a.textContent||a.title||'').trim():'';})()", result -> {
            if (browser == null || !pageUrl.equals(browser.getUrl())) return;
            String source = decodeJsString(result);
            source = SourceName.resolve(pageUrl, source, browser.getTitle());
            activeSourceName = source;
            sourceLabel.setText("shu9999.com".equals(source) ? source : source + " · shu9999.com");
        });
    }

    private void updateBrowserRail() {
        if (browser == null || browserRail == null) return;
        int range = Math.max(0, browser.contentRange() - browser.viewportExtent());
        boolean canSeek = range > dp(12);
        browserRail.setVisibility(canSeek ? View.VISIBLE : View.GONE);
        browserRail.setSeekable(canSeek);
    }

    private void updateReaderRail() {
        if (readerScroll == null || readerRail == null || readerScroll.getChildCount() == 0) return;
        int range = Math.max(0, readerScroll.contentRange() - readerScroll.viewportExtent());
        readerRail.setSeekable(range > dp(12));
    }

    private void configureNativeScrollbar(View scrollable) {
        scrollable.setVerticalScrollBarEnabled(true);
        scrollable.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        scrollable.setScrollbarFadingEnabled(true);
    }

    private LinearLayout.LayoutParams readerToolParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(48), dp(42));
        params.leftMargin = dp(2);
        return params;
    }

    private void setReaderToolsExpanded(boolean expanded) {
        readerToolsExpanded = expanded;
        if (readerToolsToggle != null) {
            readerToolsToggle.setText(expanded ? "收起" : "工具");
            readerToolsToggle.setContentDescription(expanded ? "收起阅读工具栏" : "展开阅读工具栏");
            readerToolsToggle.setVisibility(View.VISIBLE);
        }
        if (readerTools != null) {
            readerTools.setVisibility(expanded ? View.VISIBLE : View.GONE);
            for (int i = 0; i < readerTools.getChildCount(); i++) {
                View child = readerTools.getChildAt(i);
                boolean visible = expanded && (child != readerBookmark || showingRemoteReader);
                child.setVisibility(visible ? View.VISIBLE : View.GONE);
            }
        }
        if (readerWebButton != null) readerWebButton.setVisibility(expanded ? View.GONE : View.VISIBLE);
        if (readerTitle != null) readerTitle.setVisibility(expanded ? View.GONE : View.VISIBLE);
    }

    private void navigateReaderChapter(int direction) {
        if (showingLocalBook) {
            changeLocalPage(direction);
            return;
        }
        if (!showingRemoteReader || remoteReaderNavigationPending) return;
        String target = direction < 0 ? remotePreviousUrl : remoteNextUrl;
        if (TextUtils.isEmpty(target) || !isSiteUrl(target)) return;
        remoteReaderNavigationPending = true;
        pendingRemoteNavigationUrl = target;
        final int requestId = ++remoteNavigationRequestId;
        readerPrevious.setEnabled(false);
        readerNext.setEnabled(false);
        readerPageInfo.setText("正在打开章节…");
        browser.loadUrl(target);
        mainHandler.postDelayed(() -> {
            if (requestId == remoteNavigationRequestId && remoteReaderNavigationPending && target.equals(pendingRemoteNavigationUrl)) {
                failReaderExtraction("章节加载超时，请检查网络后重试");
            }
        }, 20000);
    }

    private void updateRemoteNavigationControls() {
        if (readerPrevious == null || readerNext == null) return;
        readerPrevious.setText(showingRemoteReader ? "上一章" : "上一页");
        readerNext.setText(showingRemoteReader ? "下一章" : "下一页");
        readerPrevious.setVisibility(showingRemoteReader || showingLocalBook ? View.VISIBLE : View.GONE);
        readerNext.setVisibility(showingRemoteReader || showingLocalBook ? View.VISIBLE : View.GONE);
        readerPrevious.setEnabled(showingRemoteReader ? !TextUtils.isEmpty(remotePreviousUrl) && !remoteReaderNavigationPending : localPageIndex > 0);
        readerNext.setEnabled(showingRemoteReader ? !TextUtils.isEmpty(remoteNextUrl) && !remoteReaderNavigationPending : localHasNext);
    }

    private boolean handleNavigation(String url) {
        if (url == null) return true;
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme();
        if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) return false;
        if ("tel".equalsIgnoreCase(scheme) || "mailto".equalsIgnoreCase(scheme)) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (Exception ignored) {
                toast("没有可打开此链接的应用");
            }
        }
        return true;
    }

    private void configureCrawler() {
        crawler = new WebView(this);
        crawler.setVisibility(View.INVISIBLE);
        crawler.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(crawler, new FrameLayout.LayoutParams(dp(2), dp(2), Gravity.TOP | Gravity.START));
        WebSettings settings = crawler.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(false);
        settings.setBlockNetworkImage(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        if (Build.VERSION.SDK_INT >= 21) settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        crawler.addJavascriptInterface(new DownloadBridge(), "Native");
        crawler.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request == null || request.getUrl() == null ? "" : request.getUrl().toString();
                return shouldBlockCrawlerResource(url) ? emptyCrawlerResponse() : null;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
                return shouldBlockCrawlerResource(url) ? emptyCrawlerResponse() : null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !isSiteUrl(url);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                crawlerUrl = url == null ? "" : url;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                crawlerUrl = url == null ? "" : url;
                if (!downloading || catalogReceived || !isSiteUrl(crawlerUrl)) return;
                final int runId = downloadGeneration;
                mainHandler.postDelayed(() -> {
                    if (!downloading || runId != downloadGeneration || catalogReceived) return;
                    if (sourceDiscoveryDone) probeCatalogData(); else probeBookSources();
                }, 600);
            }
        });
    }

    private void requestDownload() {
        String pageUrl = browser == null ? null : browser.getUrl();
        DownloadResume resume = findResumeForUrl(pageUrl);
        if (resume != null) {
            requestResume(resume);
            return;
        }
        String catalogUrl = deriveCatalogUrl(pageUrl);
        if (catalogUrl == null) {
            toast("先打开一本小说的目录页或章节页，再点下载整本");
            return;
        }
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingDownloadUrl = catalogUrl;
            pendingDownloadResume = null;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        beginDownload(catalogUrl, null);
    }

    private void requestResume(DownloadResume resume) {
        if (resume == null || !isSiteUrl(resume.sourceUrl)) return;
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingDownloadUrl = resume.sourceUrl;
            pendingDownloadResume = resume;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        beginDownload(resume.sourceUrl, resume);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_STORAGE) {
            String url = pendingDownloadUrl;
            DownloadResume resume = pendingDownloadResume;
            pendingDownloadUrl = null;
            pendingDownloadResume = null;
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED && url != null) {
                beginDownload(url, resume);
            } else {
                toast("需要存储权限才能保存 TXT 到下载目录");
            }
        }
    }

    private void beginDownload(String catalogUrl, DownloadResume resume) {
        downloadGeneration++;
        downloading = true;
        catalogReceived = false;
        sourceDiscoveryDone = false;
        writerReady = resume != null && resume.store != null && resume.store.exists();
        stopRequested = false;
        pauseRequested = false;
        checkpointStore = resume == null ? null : resume.store;
        checkpointManifest = resume == null ? null : resume.manifest;
        checkpointBookKey = resume == null ? "" : resume.bookKey;
        entryBookKey = resume == null ? bookKeyForUrl(catalogUrl)
                : resume.manifest.getProperty("entryBookKey", resume.bookKey);
        activeDownloadResume = resume;
        totalChapters = resume == null ? 0 : parseInt(resume.manifest.getProperty("total"), 0);
        completedChapters = resume == null ? 0 : resume.store.successfulCount(totalChapters);
        failedChapters = resume == null ? 0 : resume.store.failedCount(totalChapters);
        currentBookTitle = resume == null ? "小说" : resume.manifest.getProperty("title", "小说");
        currentBookAuthor = resume == null ? "未知作者" : resume.manifest.getProperty("author", "未知作者");
        currentBookIntro = resume == null ? "" : resume.manifest.getProperty("intro", "");
        selectedSourceName = resume == null ? "" : resume.manifest.getProperty("sourceName", "");
        outputName = resume == null ? "" : resume.manifest.getProperty("outputName", "");
        outputUri = null;
        outputFile = null;
        outputStream = null;
        progressBar.setIndeterminate(true);
        progressBar.setVisibility(View.VISIBLE);
        downloadLabel.setText("暂停");
        statusText.setText(resume == null ? "正在读取书籍信息和可用书源…"
                : "正在恢复《" + currentBookTitle + "》的下载断点…");
        crawler.loadUrl(catalogUrl);
    }

    private String deriveCatalogUrl(String currentUrl) {
        if (!isSiteUrl(currentUrl)) return null;
        Uri uri = Uri.parse(currentUrl);
        String path = uri.getEncodedPath();
        if (TextUtils.isEmpty(path)) return null;
        if (path.endsWith(".html")) {
            int slash = path.lastIndexOf('/');
            if (slash <= 0) return null;
            path = path.substring(0, slash + 1);
        } else if (!path.endsWith("/")) {
            path += "/";
        }
        String withoutTrailing = path.substring(0, path.length() - 1);
        int lastSlash = withoutTrailing.lastIndexOf('/');
        String bookId = withoutTrailing.substring(lastSlash + 1);
        try {
            bookId = URLDecoder.decode(bookId, "UTF-8");
        } catch (Exception ignored) { }
        if (!bookId.matches("[0-9]{1,12}")) return null;
        String scheme = TextUtils.isEmpty(uri.getScheme()) ? "https" : uri.getScheme();
        String host = uri.getHost();
        if (TextUtils.isEmpty(host)) return null;
        return scheme + "://" + host + path;
    }

    private void probeBookSources() {
        if (!downloading || sourceDiscoveryDone || crawler == null) return;
        final int runId = downloadGeneration;
        String js = "(function(){var runId=" + runId + ";if(window.__shuSourceProbeRun===runId)return;window.__shuSourceProbeRun=runId;var n=0;function check(){" +
                "if(!window.Native)return;var b=window.book||{};var rows=Array.prototype.slice.call(document.querySelectorAll('.all_site_list tr'));" +
                "var hasSourceLinks=rows.some(function(row){return !!row.querySelector('a[href]');});" +
                "if(hasSourceLinks||(b.book_id&&n>20)){var info={title:String(b.book_name||''),author:String(b.author||''),intro:'',sources:[]};" +
                "var intro=Array.prototype.map.call(document.querySelectorAll('.book-detail-info > .intro > p'),function(p){return (p.innerText||p.textContent||'').replace(/^\\s*简介\\s*[：:]?\\s*/,'').trim();}).filter(function(s){return !!s;}).join(String.fromCharCode(10));info.intro=intro;" +
                "rows.forEach(function(row){var links=row.querySelectorAll('a');if(!links.length)return;var a=links[0];var name=(a.innerText||'').trim();var href=a.getAttribute('href');if(!name||!href)return;" +
                "var cells=row.querySelectorAll('td');info.sources.push({name:name,url:(new URL(href,location.href)).href,count:cells.length>2?(cells[2].innerText||'').trim():'',latest:links.length>2?(links[2].innerText||'').trim():''});});" +
                "if(!info.sources.length)info.sources.push({name:'当前书源',url:location.href,count:'',latest:''});Native.onSources(runId,JSON.stringify(info));return;}" +
                "if(++n>120){Native.onError(runId,'书籍信息加载超时，请刷新目录页后再试');return;}setTimeout(check,100);}check();})();";
        crawler.evaluateJavascript(js, null);
    }

    private void handleBookSources(String json) {
        final ArrayList<BookSource> sources = new ArrayList<>();
        try {
            JSONObject info = new JSONObject(json);
            String title = cleanTitle(info.optString("title", ""));
            String author = cleanTitle(info.optString("author", ""));
            String intro = cleanIntro(info.optString("intro", ""));
            if (!"小说".equals(title)) currentBookTitle = title;
            if (!"小说".equals(author)) currentBookAuthor = author;
            currentBookIntro = intro;
            JSONArray array = info.optJSONArray("sources");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    if (item == null) continue;
                    String url = item.optString("url", "");
                    if (!isSiteUrl(url)) continue;
                    sources.add(new BookSource(item.optString("name", "书源 " + (i + 1)), url,
                            item.optString("count", ""), item.optString("latest", "")));
                }
            }
        } catch (Exception ignored) { }
        if (sources.isEmpty()) {
            sources.add(new BookSource("当前书源", crawlerUrl, "", ""));
        }
        if (activeDownloadResume != null) {
            String preferredName = activeDownloadResume.manifest.getProperty("sourceName", "");
            for (BookSource source : sources) {
                if (preferredName.equals(source.name)
                        && activeDownloadResume.bookKey.equals(bookKeyForUrl(source.url))) {
                    loadChosenSource(source);
                    return;
                }
            }
            for (BookSource source : sources) {
                if (activeDownloadResume.bookKey.equals(bookKeyForUrl(source.url))) {
                    loadChosenSource(source);
                    return;
                }
            }
            toast("原书源暂不可用，请稍后重试");
            finishDownload(true, "未找到原书源，断点已保留");
            return;
        }
        if (sources.size() == 1) {
            loadChosenSource(sources.get(0));
            return;
        }
        String[] labels = new String[sources.size()];
        for (int i = 0; i < sources.size(); i++) {
            BookSource source = sources.get(i);
            StringBuilder label = new StringBuilder(source.name);
            if (!TextUtils.isEmpty(source.count)) label.append("  ·  ").append(source.count);
            if (!TextUtils.isEmpty(source.latest)) label.append("  ·  ").append(source.latest);
            labels[i] = label.toString();
        }
        String title = "选择《" + currentBookTitle + "》的书源";
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(labels, (dialog, which) -> {
                    if (which >= 0 && which < sources.size()) loadChosenSource(sources.get(which));
                })
                .setNegativeButton("取消下载", (dialog, which) -> requestStopDownload())
                .setOnCancelListener(dialog -> requestStopDownload())
                .show();
        statusText.setText("为《" + currentBookTitle + "》选择一个书源");
        progressBar.setIndeterminate(false);
        progressBar.setProgress(0);
    }

    private void loadChosenSource(BookSource source) {
        if (!downloading || source == null || !isSiteUrl(source.url)) return;
        sourceDiscoveryDone = true;
        catalogReceived = false;
        selectedSourceName = source.name;
        statusText.setText("正在读取书源：" + source.name);
        progressBar.setIndeterminate(true);
        crawler.loadUrl(source.url);
    }

    private void probeCatalogData() {
        if (!downloading || catalogReceived || crawler == null) return;
        final int runId = downloadGeneration;
        String js = "(function(){var runId=" + runId + ";if(window.__shuProbeRun===runId)return;window.__shuProbeRun=runId;var n=0;function check(){" +
                "if(!window.Native)return;if(window.book_data&&Array.isArray(window.book_data.chapter_list)&&window.book_data.chapter_list.length){" +
                "var b=window.book_data,bookInfo=window.book||{};var title=bookInfo.book_name||(document.querySelector('.book-detail-info h2')||document.querySelector('.book-detail-info h1'));" +
                "title=typeof title==='string'?title:(title?title.innerText:(document.title||'小说'));" +
                "var author=String(bookInfo.author||'');var intro=Array.prototype.map.call(document.querySelectorAll('.book-detail-info > .intro > p'),function(p){return (p.innerText||p.textContent||'').replace(/^\\s*简介\\s*[：:]?\\s*/,'').trim();}).filter(function(s){return !!s;}).join(String.fromCharCode(10));" +
                "if(!author){var meta=(document.querySelector('.book-detail-info')||document.body).innerText;var am=meta.match(/作者\\s*[：:]\\s*([^\\n]+)/);if(am)author=am[1].trim();}" +
                "var items=b.chapter_list.slice(0," + MAX_CHAPTERS + ").map(function(c){var u=new URL(c.file_name,location.href);if(u.origin!==location.origin)return null;return {name:String(c.name||''),url:u.href};}).filter(function(x){return !!x;});" +
                "if(!items.length){Native.onError(runId,'没有找到可用章节链接');return;}if(typeof Promise==='undefined'||typeof window.fetch!=='function'){Native.onError(runId,'当前浏览器内核不支持目录下载');return;}window.__shuChapters=items;" +
                "var prepared={};try{prepared=JSON.parse(Native.onCatalog(runId,String(title),String(author),String(intro),String(location.href),JSON.stringify(items))||'{}');}catch(e){Native.onError(runId,'保存下载断点失败');return;}" +
                "var saved=prepared.completed||[],savedMap={},done=0,failed=0,nextIndex=0,active=0,paused=false,cancelled=false,ended=false,aborters=[];" +
                "saved.forEach(function(value){var i=Number(value);if(i>=0&&i<items.length&&!savedMap[i]){savedMap[i]=true;done++;}});" +
                "function requestChapter(url,index){var controller=typeof window.AbortController==='function'?new window.AbortController():null;var rejectCancel=null;var options={credentials:'include',cache:'no-store'};if(controller)options.signal=controller.signal;var timer=0;var request=Promise.resolve().then(function(){return window.fetch(url,options);}).then(function(response){if(!response.ok)throw new Error('HTTP '+response.status);return response.text();});var cancelledRequest=new Promise(function(resolve,reject){rejectCancel=reject;});aborters[index]=function(){if(controller)try{controller.abort();}catch(e){}if(rejectCancel)rejectCancel(new Error('下载暂停'));};var timeout=new Promise(function(resolve,reject){timer=setTimeout(function(){if(controller)controller.abort();reject(new Error('章节请求超时'));},20000);});return Promise.race([request,timeout,cancelledRequest]).then(function(raw){clearTimeout(timer);aborters[index]=null;return raw;},function(error){clearTimeout(timer);aborters[index]=null;throw error;});}" +
                "function finishIfIdle(){if(ended||active!==0)return;if(paused){ended=true;window.__shuPauseTask=null;Native.onPaused(runId,done,items.length,failed);return;}if(cancelled){ended=true;window.__shuCancelTask=null;Native.onComplete(runId,done,items.length,failed,true);return;}if(nextIndex>=items.length){ended=true;window.__shuPauseTask=null;window.__shuCancelTask=null;Native.onComplete(runId,done,items.length,failed,false);}}" +
                "function runChapter(i){var ch=items[i];active++;requestChapter(ch.url,i).then(function(raw){" +
                "var m=raw.match(/html_b\\s*=\\s*[\\\"']([^\\\"']+)/);var markup=raw;" +
                "if(m){var decoded=atob(m[1]);markup=decodeURIComponent(escape(decoded));}" +
                "var doc=new DOMParser().parseFromString(markup,'text/html');var entry=doc.querySelector('.entry-content');" +
                "var content=entry?entry.cloneNode(true):null;if(content){var removeNodes=content.querySelectorAll('#content_html_bottom,script,style,noscript');Array.prototype.forEach.call(removeNodes,function(n){if(n.parentNode)n.parentNode.removeChild(n);});Array.prototype.forEach.call(content.querySelectorAll('p'),function(n){var s=(n.textContent||'').replace(/\\s+/g,' ').trim();if(/^(请各位.*推广本站|正在阅读|当前章节\\s*[:：]?|下一章节\\s*[:：]?)/.test(s)&&n.parentNode)n.parentNode.removeChild(n);});}var text=content?content.innerText:'';text=text.replace(/[ \\t]+\\n/g,'\\n').replace(/\\n{3,}/g,'\\n\\n').trim();" +
                "var heading=doc.querySelector('.title h1')||doc.querySelector('h1');var chapter=heading?heading.innerText:(ch.name||('第'+(i+1)+'章'));" +
                "if(!text)throw new Error('正文区域为空');Native.onChapter(runId,i+1,items.length,String(chapter),text,true);savedMap[i]=true;done++;if(!paused&&!cancelled)Native.onProgress(runId,done,items.length,failed);}).then(function(){active--;pump();},function(e){if(!paused&&!cancelled){failed++;done++;Native.onChapter(runId,i+1,items.length,String(ch.name||('第'+(i+1)+'章')),'',false);Native.onProgress(runId,done,items.length,failed);}active--;pump();});}" +
                "function pump(){if(ended)return;if(paused||cancelled){finishIfIdle();return;}while(active<" + MAX_CONCURRENT_DOWNLOADS + "&&nextIndex<items.length){var i=nextIndex++;if(savedMap[i])continue;runChapter(i);}finishIfIdle();}" +
                "window.__shuPauseTask=function(){if(ended||paused||cancelled)return;paused=true;aborters.forEach(function(cancel){if(cancel)cancel();});pump();};" +
                "window.__shuCancelTask=function(){if(ended||cancelled)return;cancelled=true;aborters.forEach(function(cancel){if(cancel)cancel();});pump();};" +
                "Native.onProgress(runId,done,items.length,failed);pump();return;}" +
                "if(++n>120){Native.onError(runId,'目录数据加载超时，请刷新目录页后再试');return;}setTimeout(check,100);}check();})();";
        crawler.evaluateJavascript(js, null);
    }

    private void requestStopDownload() {
        if (!downloading || stopRequested) return;
        stopRequested = true;
        downloadLabel.setText("停止中");
        statusText.setText("正在停止请求并保存已完成章节…");
        if (crawler == null) { finishDownload(true, "用户停止"); return; }
        crawler.evaluateJavascript("(function(){if(typeof window.__shuCancelTask==='function'){window.__shuCancelTask();return true;}return false;})()", result -> {
            if (downloading && !"true".equals(result)) {
                crawler.stopLoading();
                finishDownload(true, "用户停止");
            }
        });
    }

    private void requestPauseDownload() {
        if (!downloading || pauseRequested) return;
        pauseRequested = true;
        downloadLabel.setText("暂停中");
        statusText.setText("正在暂停并保存已完成章节…");
        if (crawler == null) { finishDownload(true, "已暂停；目录准备好后可继续"); return; }
        crawler.evaluateJavascript("(function(){if(typeof window.__shuPauseTask==='function'){window.__shuPauseTask();return true;}return false;})()", result -> {
            if (downloading && !"true".equals(result)) {
                crawler.stopLoading();
                finishDownload(true, "已暂停；目录准备好后可继续");
            }
        });
    }

    private final class DownloadBridge {
        @JavascriptInterface
        public void onSources(int runId, String json) {
            if (!isCurrentDownload(runId) || sourceDiscoveryDone) return;
            sourceDiscoveryDone = true;
            runOnUiThread(() -> {
                if (isCurrentDownload(runId)) handleBookSources(json);
            });
        }

        @JavascriptInterface
        public String onCatalog(int runId, String title, String author, String intro,
                                String sourceUrl, String chaptersJson) {
            if (!isCurrentDownload(runId) || catalogReceived) return "{}";
            JSONArray completed = new JSONArray();
            synchronized (outputLock) {
                if (!isCurrentDownload(runId) || catalogReceived) return "{}";
                try {
                    completed = prepareDownloadCheckpoint(title, author, intro, sourceUrl, chaptersJson);
                } catch (Exception error) {
                    writerReady = false;
                    runOnUiThread(() -> {
                        if (isCurrentDownload(runId)) finishDownload(true, "无法保存下载断点");
                    });
                    return "{}";
                }
                catalogReceived = true;
                totalChapters = Math.max(0, Math.min(totalChapters, MAX_CHAPTERS));
                completedChapters = checkpointStore.successfulCount(totalChapters);
                failedChapters = checkpointStore.failedCount(totalChapters);
                writerReady = true;
            }
            JSONObject response = new JSONObject();
            try { response.put("completed", completed); } catch (JSONException ignored) { }
            runOnUiThread(() -> {
                if (!isCurrentDownload(runId)) return;
                if (!writerReady) {
                    Toast.makeText(MainActivity.this, "创建下载断点失败", Toast.LENGTH_LONG).show();
                    requestStopDownload();
                    return;
                }
                progressBar.setIndeterminate(false);
                progressBar.setMax(Math.max(1, totalChapters));
                progressBar.setProgress(completedChapters);
                statusText.setText("《" + currentBookTitle + "》 · 已保存 " + completedChapters + "/" + totalChapters + " 章");
            });
            return response.toString();
        }

        @JavascriptInterface
        public void onChapter(int runId, int index, int total, String title, String content, boolean success) {
            if (!isCurrentDownload(runId) || !writerReady) return;
            synchronized (outputLock) {
                if (!isCurrentDownload(runId) || !writerReady || index < 1 || index > totalChapters) return;
                if (success && content != null && content.length() > 0) {
                    String body = content.length() > 300000 ? content.substring(0, 300000) + "\n[正文过长，已截断]" : content;
                    title = cleanTitle(title);
                    try { checkpointStore.saveChapter(index, title, body.trim(), true); }
                    catch (Exception error) { writerReady = false; }
                } else {
                    try { checkpointStore.saveChapter(index, cleanTitle(title), "", false); }
                    catch (Exception error) { writerReady = false; }
                }
                if (writerReady) {
                    completedChapters = checkpointStore.successfulCount(totalChapters);
                    failedChapters = checkpointStore.failedCount(totalChapters);
                } else {
                    mainHandler.post(() -> {
                        if (downloading) requestPauseDownload();
                    });
                }
            }
        }

        @JavascriptInterface
        public void onProgress(int runId, int done, int total, int failures) {
            if (!isCurrentDownload(runId)) return;
            runOnUiThread(() -> {
                if (!isCurrentDownload(runId)) return;
                progressBar.setIndeterminate(false);
                progressBar.setMax(Math.max(1, total));
                progressBar.setProgress(Math.min(done, Math.max(1, total)));
                String percent = total <= 0 ? "" : " · " + (done * 100 / total) + "%";
                statusText.setText("《" + currentBookTitle + "》 · " + done + "/" + total + " 章" + percent);
            });
        }

        @JavascriptInterface
        public void onComplete(int runId, int done, int total, int failures, boolean stopped) {
            if (!isCurrentDownload(runId)) return;
            runOnUiThread(() -> {
                if (!isCurrentDownload(runId)) return;
                int failureCount = checkpointStore == null ? failures : checkpointStore.failedCount(totalChapters);
                boolean partial = stopped || failureCount > 0
                        || (checkpointStore != null && checkpointStore.hasPending(totalChapters));
                String message = stopped
                        ? (pauseRequested ? "已暂停" : "已停止")
                        : (failureCount > 0 ? "下载结束，" + failureCount + " 章失败，可继续下载" : "下载完成");
                finishDownload(partial, message);
            });
        }

        @JavascriptInterface
        public void onPaused(int runId, int done, int total, int failures) {
            if (!isCurrentDownload(runId)) return;
            runOnUiThread(() -> {
                if (!isCurrentDownload(runId)) return;
                finishDownload(true, "已暂停，已保存 " + completedChapters + "/" + totalChapters + " 章");
            });
        }

        @JavascriptInterface
        public void onError(int runId, String message) {
            if (!isCurrentDownload(runId)) return;
            runOnUiThread(() -> {
                if (!isCurrentDownload(runId)) return;
                finishDownload(true, TextUtils.isEmpty(message) ? "目录读取失败" : message);
            });
        }
    }

    private JSONArray prepareDownloadCheckpoint(String title, String author, String intro,
                                                String sourceUrl, String chaptersJson) throws Exception {
        if (!isSiteUrl(sourceUrl)) throw new IOException("untrusted chapter source");
        String sourceCatalogUrl = deriveCatalogUrl(sourceUrl);
        if (sourceCatalogUrl == null) throw new IOException("invalid source catalog URL");
        JSONArray chapters = new JSONArray(chaptersJson);
        if (chapters.length() == 0 || chapters.length() > MAX_CHAPTERS) {
            throw new IOException("invalid chapter count");
        }
        String bookKey = bookKeyForUrl(sourceCatalogUrl);
        if (TextUtils.isEmpty(bookKey)) throw new IOException("invalid book id");
        String storeKey = sha256(sourceCatalogUrl + "\n" + chaptersJson);
        File root = new File(getFilesDir(), "download-checkpoints");
        checkpointStore = new DownloadCheckpointStore(new File(root, storeKey));
        checkpointManifest = checkpointStore.readManifest();
        checkpointBookKey = bookKey;
        currentBookTitle = cleanTitle(title);
        currentBookAuthor = cleanTitle(author);
        if (TextUtils.isEmpty(currentBookAuthor) || "小说".equals(currentBookAuthor)) {
            currentBookAuthor = "未知作者";
        }
        currentBookIntro = cleanIntro(intro);
        if (TextUtils.isEmpty(selectedSourceName)) {
            selectedSourceName = SourceName.resolve(sourceUrl, "", "");
        }
        totalChapters = chapters.length();

        Properties manifest = checkpointManifest;
        manifest.setProperty("bookKey", bookKey);
        if (TextUtils.isEmpty(manifest.getProperty("entryBookKey"))) {
            manifest.setProperty("entryBookKey", entryBookKey);
        }
        manifest.setProperty("sourceUrl", sourceCatalogUrl);
        manifest.setProperty("sourceName", selectedSourceName);
        manifest.setProperty("title", currentBookTitle);
        manifest.setProperty("author", currentBookAuthor);
        manifest.setProperty("intro", currentBookIntro);
        manifest.setProperty("total", String.valueOf(totalChapters));
        for (int i = 0; i < chapters.length(); i++) {
            JSONObject chapter = chapters.optJSONObject(i);
            if (chapter == null) throw new IOException("invalid chapter entry");
            String url = chapter.optString("url", "");
            if (!isSiteUrl(url)) throw new IOException("untrusted chapter URL");
            manifest.setProperty("chapter." + (i + 1) + ".title",
                    cleanTitle(chapter.optString("name", "第" + (i + 1) + "章")));
            manifest.setProperty("chapter." + (i + 1) + ".url", url);
        }
        checkpointStore.writeManifest(manifest);
        JSONArray completed = new JSONArray();
        for (Integer index : checkpointStore.completedIndices(totalChapters)) completed.put(index);
        outputName = manifest.getProperty("outputName", "");
        return completed;
    }

    private String bookKeyForUrl(String url) {
        String catalog = deriveCatalogUrl(url);
        if (catalog == null) return "";
        String path = Uri.parse(catalog).getPath();
        if (TextUtils.isEmpty(path)) return "";
        while (path.endsWith("/") && path.length() > 1) path = path.substring(0, path.length() - 1);
        int slash = path.lastIndexOf('/');
        String id = slash >= 0 ? path.substring(slash + 1) : path;
        return id.matches("[0-9]{1,12}") ? id : "";
    }

    private DownloadResume findResumeForUrl(String url) {
        String bookKey = bookKeyForUrl(url);
        if (TextUtils.isEmpty(bookKey)) return null;
        File root = new File(getFilesDir(), "download-checkpoints");
        File[] directories = root.listFiles();
        if (directories == null) return null;
        DownloadResume newest = null;
        long newestTime = Long.MIN_VALUE;
        for (File directory : directories) {
            if (!directory.isDirectory()) continue;
            DownloadCheckpointStore store = new DownloadCheckpointStore(directory);
            try {
                Properties manifest = store.readManifest();
                int total = parseInt(manifest.getProperty("total"), 0);
                String selectedKey = manifest.getProperty("bookKey", "");
                String entryKey = manifest.getProperty("entryBookKey", selectedKey);
                if (total <= 0 || !(bookKey.equals(selectedKey) || bookKey.equals(entryKey)) || !store.hasPending(total)) continue;
                String sourceUrl = manifest.getProperty("sourceUrl", "");
                if (!isSiteUrl(sourceUrl)) continue;
                long changed = new File(directory, "task.properties").lastModified();
                if (newest == null || changed > newestTime) {
                    newest = new DownloadResume(store, manifest, bookKey);
                    newestTime = changed;
                }
            } catch (Exception ignored) { }
        }
        return newest;
    }

    private ArrayList<DownloadResume> listResumeTasks() {
        ArrayList<DownloadResume> result = new ArrayList<>();
        File root = new File(getFilesDir(), "download-checkpoints");
        File[] directories = root.listFiles();
        if (directories == null) return result;
        for (File directory : directories) {
            if (!directory.isDirectory()) continue;
            DownloadCheckpointStore store = new DownloadCheckpointStore(directory);
            try {
                Properties manifest = store.readManifest();
                int total = parseInt(manifest.getProperty("total"), 0);
                if (total > 0 && store.hasPending(total) && isSiteUrl(manifest.getProperty("sourceUrl", ""))) {
                    result.add(new DownloadResume(store, manifest, manifest.getProperty("bookKey", "")));
                }
            } catch (Exception ignored) { }
        }
        java.util.Collections.sort(result, (a, b) -> Long.compare(
                new File(b.store.getDirectory(), "task.properties").lastModified(),
                new File(a.store.getDirectory(), "task.properties").lastModified()));
        return result;
    }

    private void updateDownloadButton(String url) {
        if (downloadLabel == null || downloading) return;
        downloadLabel.setText(findResumeForUrl(url) == null ? "下载整本" : "继续下载");
    }

    private static int parseInt(String value, int fallback) {
        try { return Integer.parseInt(value); } catch (Exception ignored) { return fallback; }
    }

    private static String sha256(String value) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes("UTF-8"));
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte item : digest) hex.append(String.format(Locale.ROOT, "%02x", item & 0xff));
        return hex.toString();
    }

    private boolean isCurrentDownload(int runId) {
        return runId == downloadGeneration && downloading && isTrustedCrawlerPage();
    }

    private boolean shouldBlockCrawlerResource(String url) {
        if (!isSiteUrl(url)) return true;
        try {
            return "/static/tp2/d.js".equals(Uri.parse(url).getPath());
        } catch (Exception ignored) {
            return true;
        }
    }

    private WebResourceResponse emptyCrawlerResponse() {
        return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
    }

    private boolean isTrustedCrawlerPage() {
        return isSiteUrl(crawlerUrl);
    }

    private boolean openCheckpointOutput() {
        if (checkpointStore == null || checkpointManifest == null) return false;
        try {
            String stem = cleanFileName(currentBookTitle) + "_" + cleanFileName(currentBookAuthor);
            outputName = checkpointManifest.getProperty("outputName", "");
            if (TextUtils.isEmpty(outputName)) outputName = availableOutputName(stem);
            if (Build.VERSION.SDK_INT >= 29) {
                String savedUri = checkpointManifest.getProperty("outputUri", "");
                if (!TextUtils.isEmpty(savedUri)) {
                    outputUri = Uri.parse(savedUri);
                    ContentValues pending = new ContentValues();
                    pending.put("is_pending", 1);
                    getContentResolver().update(outputUri, pending, null, null);
                } else {
                    Uri collection = Uri.parse("content://media/external/downloads");
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.MediaColumns.DISPLAY_NAME, outputName);
                    values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                    values.put("relative_path", Environment.DIRECTORY_DOWNLOADS + "/ShuPage/");
                    values.put("is_pending", 1);
                    outputUri = getContentResolver().insert(collection, values);
                    if (outputUri == null) return false;
                    checkpointManifest.setProperty("outputUri", outputUri.toString());
                }
                outputStream = getContentResolver().openOutputStream(outputUri, "w");
                if (outputStream == null) return false;
            } else {
                File folder = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ShuPage");
                if (!folder.exists() && !folder.mkdirs()) return false;
                String savedPath = checkpointManifest.getProperty("outputPath", "");
                outputFile = TextUtils.isEmpty(savedPath) ? new File(folder, outputName) : new File(savedPath);
                outputName = outputFile.getName();
                outputStream = new FileOutputStream(outputFile, false);
                checkpointManifest.setProperty("outputPath", outputFile.getAbsolutePath());
            }
            checkpointManifest.setProperty("outputName", outputName);
            checkpointStore.writeManifest(checkpointManifest);
            return true;
        } catch (Exception e) {
            closeOutputQuietly();
            return false;
        }
    }

    private String availableOutputName(String stem) {
        String name = stem + ".txt";
        if (!downloadNameExists(name)) return name;
        for (int i = 2; i < 1000; i++) {
            name = stem + "_" + i + ".txt";
            if (!downloadNameExists(name)) return name;
        }
        return stem + "_" + System.currentTimeMillis() + ".txt";
    }

    private boolean downloadNameExists(String name) {
        if (Build.VERSION.SDK_INT >= 29) {
            Uri collection = Uri.parse("content://media/external/downloads");
            try (Cursor cursor = getContentResolver().query(collection, new String[]{"_id"},
                    "_display_name=? AND relative_path=?",
                    new String[]{name, Environment.DIRECTORY_DOWNLOADS + "/ShuPage/"}, null)) {
                return cursor != null && cursor.moveToFirst();
            } catch (Exception ignored) {
                return false;
            }
        }
        File folder = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ShuPage");
        return new File(folder, name).exists();
    }

    private void finishDownload(boolean partial, String message) {
        synchronized (outputLock) {
            if (!downloading) return;
            downloading = false;
            stopRequested = false;
            pauseRequested = false;
        }
        boolean outputSaved = false;
        boolean hasPending = false;
        if (writerReady && checkpointStore != null) {
            try {
                int succeeded = checkpointStore.successfulCount(totalChapters);
                int failed = checkpointStore.failedCount(totalChapters);
                hasPending = checkpointStore.hasPending(totalChapters);
                if (openCheckpointOutput()) {
                    outputStream.write((currentBookTitle + "\n作者：" + currentBookAuthor + "\n简介：" + currentBookIntro
                            + "\n共" + totalChapters + "章\n\n").getBytes("UTF-8"));
                    ArrayList<String> titles = new ArrayList<>();
                    for (int i = 1; i <= totalChapters; i++) {
                        DownloadCheckpointStore.ChapterResult saved = checkpointStore.readChapter(i);
                        String fallback = checkpointManifest.getProperty("chapter." + i + ".title", "第" + i + "章");
                        titles.add(saved != null && !TextUtils.isEmpty(saved.title) ? saved.title : fallback);
                    }
                    succeeded = checkpointStore.writeOrderedBody(outputStream, titles);
                    failed = checkpointStore.failedCount(totalChapters);
                    int missing = Math.max(0, totalChapters - succeeded - failed);
                    outputStream.write(("\n\n—— 下载记录 ——\n已保存章节：" + succeeded + "/" + totalChapters
                            + "\n失败章节：" + failed + "\n尚未下载：" + missing
                            + "\n状态：" + (hasPending || partial ? "可继续" : "完成") + "\n").getBytes("UTF-8"));
                    closeOutputQuietly();
                    if (outputUri != null && Build.VERSION.SDK_INT >= 29) {
                        ContentValues values = new ContentValues();
                        values.put("is_pending", 0);
                        getContentResolver().update(outputUri, values, null, null);
                    }
                    outputSaved = true;
                    if (!hasPending) {
                        checkpointStore.delete();
                        checkpointStore = null;
                        checkpointManifest = null;
                        checkpointBookKey = "";
                    }
                }
            } catch (Exception error) {
                closeOutputQuietly();
                writerReady = false;
                message = "TXT 导出失败，已保留断点";
            }
        } else if (checkpointStore != null) {
            hasPending = checkpointStore.hasPending(totalChapters);
        } else {
            closeOutputQuietly();
        }
        progressBar.setIndeterminate(false);
        progressBar.setVisibility(View.INVISIBLE);
        updateDownloadButton(browser == null ? null : browser.getUrl());
        if (outputSaved) {
            statusText.setText(message + " · " + outputName);
            Toast.makeText(this, message + "，TXT 已保存到 Download/ShuPage", Toast.LENGTH_LONG).show();
        } else {
            statusText.setText(message);
            if (!TextUtils.isEmpty(checkpointBookKey) && hasPending) {
                Toast.makeText(this, message + "，可稍后继续", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void closeOutputQuietly() {
        try { if (outputStream != null) outputStream.flush(); } catch (Exception ignored) { }
        try { if (outputStream != null) outputStream.close(); } catch (Exception ignored) { }
        outputStream = null;
    }

    private void showReaderFromPage() {
        if (browser == null || TextUtils.isEmpty(browser.getUrl())) return;
        final String requestedUrl = browser.getUrl();
        final int extraction = ++remoteReaderExtractionGeneration;
        String js = "(function(){var e=document.querySelector('.entry-content');if(!e)return null;var c=e.cloneNode(true);" +
                "var removeNodes=c.querySelectorAll('#content_html_bottom,script,style,noscript');Array.prototype.forEach.call(removeNodes,function(n){if(n.parentNode)n.parentNode.removeChild(n);});" +
                "Array.prototype.forEach.call(c.querySelectorAll('p'),function(n){var s=(n.textContent||'').replace(/\\s+/g,' ').trim();" +
                "if(/^(请各位.*推广本站|正在阅读|当前章节\\s*[:：]?|下一章节\\s*[:：]?)/.test(s)&&n.parentNode)n.parentNode.removeChild(n);});" +
                "var h=document.querySelector('.title h1')||document.querySelector('h1');function adjacent(sel,delta){var a=document.querySelector(sel);var href=a&&a.getAttribute('href');if(href&&href!=='#'&&href!=='./'&&href!=='../')return (new URL(href,location.href)).href;" +
                "var list=window.book_data&&window.book_data.chapter_list;if(!Array.isArray(list))return '';var path=location.pathname,index=-1;for(var i=0;i<list.length;i++){try{if((new URL(list[i].file_name,location.href)).pathname===path){index=i;break;}}catch(e){}}" +
                "var item=index>=0?list[index+delta]:null;return item?(new URL(item.file_name,location.href)).href:'';}" +
                "var logo=document.querySelector('#header .header-logo h1 a');var source=logo?(logo.textContent||logo.title||'').trim():'';" +
                "return JSON.stringify({title:h?h.innerText:(document.title||'章节'),text:c.innerText,url:location.href,source:source," +
                "previous:adjacent('.pre_chapter[rel=prev]',-1),next:adjacent('.next_chapter[rel=next]',1)});})()";
        browser.evaluateJavascript(js, result -> {
            if (extraction != remoteReaderExtractionGeneration || browser == null) return;
            if (!requestedUrl.equals(browser.getUrl())) {
                if (remoteReaderNavigationPending) failReaderExtraction("页面已切换，保留当前章节");
                return;
            }
            String payload = decodeJsString(result);
            if (TextUtils.isEmpty(payload) || "null".equals(payload)) {
                failReaderExtraction("这个页面暂时没有可提取的正文");
                return;
            }
            try {
                JSONObject data = new JSONObject(payload);
                String nextTitle = data.optString("title", "阅读模式");
                String nextText = data.optString("text", "").trim();
                String nextUrl = data.optString("url", requestedUrl);
                String nextSource = SourceName.resolve(nextUrl, data.optString("source", ""), browser.getTitle());
                String previous = data.optString("previous", "");
                String next = data.optString("next", "");
                if (TextUtils.isEmpty(nextText) || !isSiteUrl(nextUrl) || !requestedUrl.equals(nextUrl)) {
                    failReaderExtraction("正文暂时无法读取，已保留当前章节");
                    return;
                }
                if (!isSiteUrl(previous)) previous = "";
                if (!isSiteUrl(next)) next = "";

                remoteReaderTitle = nextTitle;
                remoteReaderText = nextText;
                remoteReaderUrl = nextUrl;
                activeSourceName = nextSource;
                remotePreviousUrl = previous;
                remoteNextUrl = next;
                showingLocalBook = false;
                showingRemoteReader = true;
                remoteNavigationRequestId++;
                remoteReaderNavigationPending = false;
                pendingRemoteNavigationUrl = "";
                localBook = null;
                readerTitle.setText(remoteReaderTitle);
                readerSourceLabel.setText(activeSourceName);
                readerBody.setText(remoteReaderText);
                readerPageInfo.setText("纯净阅读 · " + remoteReaderText.length() + " 字符");
                updateRemoteNavigationControls();
                setReaderToolsExpanded(readerToolsExpanded);
                readerPanel.setVisibility(View.VISIBLE);
                readerPanel.bringToFront();
                applyReaderTheme();
                readerBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize);
                readerScroll.post(() -> {
                    readerScroll.scrollTo(0, 0);
                    updateReaderRail();
                });
            } catch (Exception e) {
                failReaderExtraction("正文解析失败，请刷新页面后再试");
            }
        });
    }

    private void failReaderExtraction(String message) {
        if (remoteReaderNavigationPending) {
            remoteNavigationRequestId++;
            remoteReaderNavigationPending = false;
            pendingRemoteNavigationUrl = "";
            updateRemoteNavigationControls();
            readerPageInfo.setText("新章节未能读取，已保留当前正文");
        }
        toast(message);
    }

    private void hideReader() {
        remoteReaderExtractionGeneration++;
        if (readerPanel != null) readerPanel.setVisibility(View.GONE);
        showingLocalBook = false;
        showingRemoteReader = false;
        remoteNavigationRequestId++;
        remoteReaderNavigationPending = false;
        pendingRemoteNavigationUrl = "";
        remotePreviousUrl = "";
        remoteNextUrl = "";
        setReaderToolsExpanded(false);
        localBook = null;
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(Color.rgb(20, 36, 42));
            getWindow().setNavigationBarColor(Color.rgb(20, 36, 42));
        }
    }

    private void changeFont(int delta) {
        int oldRange = readerScroll == null || readerScroll.getChildCount() == 0 ? 0
                : Math.max(0, readerScroll.getChildAt(0).getHeight() - readerScroll.getHeight());
        float scrollFraction = oldRange > 0 ? (float) readerScroll.getScrollY() / oldRange : 0f;
        fontSize = Math.max(14, Math.min(32, fontSize + delta));
        preferences.edit().putInt("reader_font", fontSize).apply();
        readerBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize);
        if (readerScroll != null) readerScroll.post(() -> {
            int range = readerScroll.getChildCount() == 0 ? 0
                    : Math.max(0, readerScroll.getChildAt(0).getHeight() - readerScroll.getHeight());
            readerScroll.scrollTo(0, Math.round(range * scrollFraction));
            updateReaderRail();
        });
    }

    private void cycleReaderTheme() {
        readerTheme = (readerTheme + 1) % 3;
        preferences.edit().putInt("reader_theme", readerTheme).apply();
        applyReaderTheme();
    }

    private void applyReaderTheme() {
        if (readerPanel == null) return;
        int background;
        int foreground;
        int controls;
        if (readerTheme == 1) {
            background = Color.rgb(27, 30, 31);
            foreground = Color.rgb(220, 218, 208);
            controls = Color.rgb(47, 53, 53);
        } else if (readerTheme == 2) {
            background = Color.rgb(242, 232, 210);
            foreground = Color.rgb(76, 60, 43);
            controls = Color.rgb(230, 216, 189);
        } else {
            background = Color.rgb(249, 247, 240);
            foreground = Color.rgb(48, 47, 42);
            controls = Color.rgb(235, 233, 225);
        }
        readerPanel.setBackgroundColor(background);
        if (readerTools != null) {
            readerTools.setBackground(rounded(background, 14, Color.rgb(205, 201, 188), 1));
            for (int i = 0; i < readerTools.getChildCount(); i++) {
                TextView action = (TextView) readerTools.getChildAt(i);
                action.setTextColor(foreground);
                action.setBackground(rounded(controls, 12, Color.rgb(205, 201, 188), 1));
            }
        }
        if (readerWebButton != null) {
            readerWebButton.setTextColor(foreground);
            readerWebButton.setBackground(rounded(controls, 12, Color.rgb(205, 201, 188), 1));
        }
        if (readerToolsToggle != null) {
            readerToolsToggle.setTextColor(foreground);
            readerToolsToggle.setBackground(rounded(controls, 12, Color.rgb(205, 201, 188), 1));
        }
        if (readerSourceLabel != null) readerSourceLabel.setTextColor(foreground);
        if (readerBody != null) readerBody.setTextColor(foreground);
        if (readerTitle != null) readerTitle.setTextColor(foreground);
        if (readerPageInfo != null) readerPageInfo.setTextColor(foreground);
        if (readerPrevious != null) readerPrevious.setBackground(rounded(controls, 12, Color.rgb(205, 201, 188), 1));
        if (readerNext != null) readerNext.setBackground(rounded(controls, 12, Color.rgb(205, 201, 188), 1));
        if (readerBookmark != null) readerBookmark.setBackground(rounded(controls, 12, Color.rgb(205, 201, 188), 1));
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(background);
            getWindow().setNavigationBarColor(background);
        }
    }

    private void addBookmark() {
        if (TextUtils.isEmpty(remoteReaderUrl) || !isSiteUrl(remoteReaderUrl)) {
            toast("当前页面没有可收藏的章节链接");
            return;
        }
        JSONArray saved;
        try { saved = new JSONArray(preferences.getString("bookmarks", "[]")); }
        catch (Exception e) { saved = new JSONArray(); }
        JSONArray next = new JSONArray();
        boolean replaced = false;
        for (int i = 0; i < saved.length(); i++) {
            JSONObject item = saved.optJSONObject(i);
            if (item == null) continue;
            if (remoteReaderUrl.equals(item.optString("url"))) {
                if (!replaced) {
                    next.put(bookmarkJson(remoteReaderTitle, remoteReaderUrl));
                    replaced = true;
                }
            } else {
                next.put(item);
            }
        }
        if (!replaced) next.put(bookmarkJson(remoteReaderTitle, remoteReaderUrl));
        while (next.length() > 100) {
            JSONArray trimmed = new JSONArray();
            for (int i = 1; i < next.length(); i++) trimmed.put(next.opt(i));
            next = trimmed;
        }
        preferences.edit().putString("bookmarks", next.toString()).apply();
        toast("已收藏这一章");
    }

    private JSONObject bookmarkJson(String title, String url) {
        JSONObject item = new JSONObject();
        try {
            item.put("title", title);
            item.put("url", url);
            item.put("saved", System.currentTimeMillis());
        } catch (JSONException ignored) { }
        return item;
    }

    private void showShelf() {
        ArrayList<BookFile> files = listDownloadedFiles();
        ArrayList<Bookmark> marks = listBookmarks();
        ArrayList<DownloadResume> resumes = listResumeTasks();
        Dialog dialog = new Dialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        box.setBackground(rounded(Color.rgb(249, 248, 244), 20, Color.TRANSPARENT, 0));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("我的书架", 19, INK, true);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, dp(44), 1f));
        TextView dismiss = readerControl("完成");
        dismiss.setOnClickListener(v -> dialog.dismiss());
        titleRow.addView(dismiss, new LinearLayout.LayoutParams(dp(58), dp(38)));
        box.addView(titleRow);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(0, dp(3), 0, dp(8));
        TextView downloadsTab = shelfTab("下载 " + files.size(), true);
        TextView bookmarksTab = shelfTab("书签 " + marks.size(), false);
        tabs.addView(downloadsTab, new LinearLayout.LayoutParams(0, dp(42), 1f));
        LinearLayout.LayoutParams tab2Lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        tab2Lp.leftMargin = dp(7);
        tabs.addView(bookmarksTab, tab2Lp);
        box.addView(tabs);

        ListView list = new ListView(this);
        list.setDividerHeight(dp(1));
        box.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        boolean[] showingFiles = new boolean[]{true};
        Runnable refresh = () -> {
            ArrayList<String> rows = new ArrayList<>();
            downloadsTab.setText("下载 " + files.size());
            bookmarksTab.setText("书签 " + marks.size());
            if (showingFiles[0]) {
                resumes.clear();
                resumes.addAll(listResumeTasks());
                for (DownloadResume resume : resumes) {
                    int total = parseInt(resume.manifest.getProperty("total"), 0);
                    int done = resume.store.successfulCount(total);
                    rows.add("↻ 继续《" + resume.manifest.getProperty("title", "小说") + "》  " + done + "/" + total + " 章");
                }
                for (BookFile file : files) rows.add(file.displayName);
                downloadsTab.setBackground(rounded(Color.rgb(225, 236, 229), 12, Color.TRANSPARENT, 0));
                bookmarksTab.setBackground(rounded(Color.TRANSPARENT, 12, Color.TRANSPARENT, 0));
            } else {
                for (Bookmark mark : marks) rows.add("🔖 " + mark.title);
                bookmarksTab.setBackground(rounded(Color.rgb(225, 236, 229), 12, Color.TRANSPARENT, 0));
                downloadsTab.setBackground(rounded(Color.TRANSPARENT, 12, Color.TRANSPARENT, 0));
            }
            if (rows.isEmpty()) rows.add(showingFiles[0] ? "还没有下载的小说" : "还没有收藏章节");
            list.setAdapter(new ArrayAdapter<>(MainActivity.this, android.R.layout.simple_list_item_1, rows));
        };
        downloadsTab.setOnClickListener(v -> { showingFiles[0] = true; refresh.run(); });
        bookmarksTab.setOnClickListener(v -> { showingFiles[0] = false; refresh.run(); });
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (showingFiles[0]) {
                if (position < resumes.size()) {
                    DownloadResume resume = resumes.get(position);
                    dialog.dismiss();
                    requestResume(resume);
                } else if (position - resumes.size() < files.size()) {
                    dialog.dismiss();
                    openLocalBook(files.get(position - resumes.size()));
                }
            } else if (position < marks.size()) {
                Bookmark mark = marks.get(position);
                dialog.dismiss();
                hideReader();
                browser.loadUrl(mark.url);
            }
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            if (showingFiles[0] && position < resumes.size()) {
                DownloadResume resume = resumes.get(position);
                String resumeTitle = resume.manifest.getProperty("title", "小说");
                new AlertDialog.Builder(this).setTitle("删除续传任务")
                        .setMessage("确定删除《" + resumeTitle + "》已保存的章节断点吗？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (d, which) -> {
                            resume.store.delete();
                            resumes.remove(position);
                            refresh.run();
                            updateDownloadButton(browser == null ? null : browser.getUrl());
                            toast("已删除续传任务");
                        }).show();
                return true;
            }
            if (showingFiles[0] && position >= resumes.size()
                    && position - resumes.size() < files.size()) {
                int filePosition = position - resumes.size();
                BookFile file = files.get(filePosition);
                new AlertDialog.Builder(this).setTitle("删除下载文件")
                        .setMessage("确定删除“" + file.displayName + "”吗？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (d, which) -> {
                            if (deleteBookFile(file)) {
                                files.remove(filePosition);
                                refresh.run();
                                toast("已删除下载文件");
                            } else toast("删除失败，请检查文件权限");
                        }).show();
                return true;
            }
            if (!showingFiles[0] && position < marks.size()) {
                Bookmark mark = marks.get(position);
                new AlertDialog.Builder(this).setTitle("删除书签")
                        .setMessage("确定移除“" + mark.title + "”吗？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (d, which) -> {
                            deleteBookmark(mark);
                            for (int i = marks.size() - 1; i >= 0; i--) {
                                if (mark.url.equals(marks.get(i).url)) marks.remove(i);
                            }
                            refresh.run();
                            toast("已删除书签");
                        }).show();
                return true;
            }
            return false;
        });
        refresh.run();
        box.addView(text("点按打开 · 长按删除    TXT 保存位置：Download/ShuPage", 11, MUTED, false));
        dialog.setContentView(box);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(28), dp(460)),
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.72f));
        }
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(28), dp(460)),
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.72f));
        }
    }

    private boolean deleteBookFile(BookFile file) {
        try {
            if (file.uri != null) return getContentResolver().delete(file.uri, null, null) > 0;
            return file.file != null && file.file.delete();
        } catch (Exception e) {
            return false;
        }
    }

    private void deleteBookmark(Bookmark mark) {
        JSONArray saved;
        try { saved = new JSONArray(preferences.getString("bookmarks", "[]")); }
        catch (Exception e) { saved = new JSONArray(); }
        JSONArray remaining = new JSONArray();
        for (int i = 0; i < saved.length(); i++) {
            JSONObject item = saved.optJSONObject(i);
            if (item != null && !mark.url.equals(item.optString("url", ""))) remaining.put(item);
        }
        preferences.edit().putString("bookmarks", remaining.toString()).apply();
    }

    private ArrayList<BookFile> listDownloadedFiles() {
        ArrayList<BookFile> result = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 29) {
            Uri collection = Uri.parse("content://media/external/downloads");
            String[] projection = {"_id", MediaStore.MediaColumns.DISPLAY_NAME, "relative_path", "_size", "date_added"};
            try (Cursor cursor = getContentResolver().query(collection, projection, "relative_path=?",
                    new String[]{Environment.DIRECTORY_DOWNLOADS + "/ShuPage/"}, "date_added DESC")) {
                if (cursor != null) {
                    int idCol = cursor.getColumnIndex("_id");
                    int nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
                    int sizeCol = cursor.getColumnIndex("_size");
                    while (cursor.moveToNext()) {
                        long id = cursor.getLong(idCol);
                        String name = nameCol >= 0 ? cursor.getString(nameCol) : "小说.txt";
                        long size = sizeCol >= 0 ? cursor.getLong(sizeCol) : 0;
                        Uri item = Uri.withAppendedPath(collection, String.valueOf(id));
                        result.add(new BookFile(name, size, item, null));
                    }
                }
            } catch (Exception ignored) { }
        } else {
            File folder = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ShuPage");
            File[] files = folder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".txt"));
            if (files != null) {
                java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                for (File file : files) result.add(new BookFile(file.getName(), file.length(), null, file));
            }
        }
        return result;
    }

    private ArrayList<Bookmark> listBookmarks() {
        ArrayList<Bookmark> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(preferences.getString("bookmarks", "[]"));
            for (int i = array.length() - 1; i >= 0; i--) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                String url = obj.optString("url", "");
                if (!isSiteUrl(url)) continue;
                result.add(new Bookmark(obj.optString("title", "章节"), url));
            }
        } catch (Exception ignored) { }
        return result;
    }

    private void openLocalBook(BookFile file) {
        localBook = file;
        localPageStarts.clear();
        localPageStarts.add(0L);
        localPageIndex = 0;
        showingLocalBook = true;
        showingRemoteReader = false;
        remoteReaderNavigationPending = false;
        pendingRemoteNavigationUrl = "";
        remotePreviousUrl = "";
        remoteNextUrl = "";
        remoteReaderUrl = "";
        setReaderToolsExpanded(false);
        updateRemoteNavigationControls();
        readerBookmark.setVisibility(View.GONE);
        readerSourceLabel.setText("本地 TXT");
        readerTitle.setText(file.displayName);
        readerPrevious.setVisibility(View.VISIBLE);
        readerNext.setVisibility(View.VISIBLE);
        readerPanel.setVisibility(View.VISIBLE);
        readerPanel.bringToFront();
        applyReaderTheme();
        loadLocalPage(0L);
    }

    private void loadLocalPage(long start) {
        if (localBook == null) return;
        try {
            InputStream input = localBook.uri != null
                    ? getContentResolver().openInputStream(localBook.uri)
                    : new FileInputStream(localBook.file);
            if (input == null) throw new IllegalStateException("文件打不开");
            skipFully(input, start);
            byte[] bytes = new byte[PAGE_BYTES + 4];
            int count = 0;
            while (count < bytes.length) {
                int read = input.read(bytes, count, bytes.length - count);
                if (read < 0) break;
                count += read;
            }
            input.close();
            if (count > PAGE_BYTES) count = PAGE_BYTES;
            int end = count;
            if (start + count < localBook.size) {
                for (int i = count - 1; i >= 0; i--) {
                    if (bytes[i] == '\n') { end = i + 1; break; }
                }
                while (end > 0 && start + end < localBook.size && (bytes[end] & 0xC0) == 0x80) end--;
            }
            if (end <= 0 && count > 0) end = count;
            String text = new String(bytes, 0, end, "UTF-8");
            currentLocalPageBytes = end;
            readerBody.setText(text);
            readerBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSize);
            localHasNext = start + end < localBook.size;
            readerPrevious.setEnabled(localPageIndex > 0);
            readerNext.setEnabled(localHasNext);
            updateRemoteNavigationControls();
            long percent = localBook.size <= 0 ? 100 : Math.min(100, (start + end) * 100 / localBook.size);
            readerPageInfo.setText("第 " + (localPageIndex + 1) + " 页 · " + percent + "%");
            readerScroll.post(() -> {
                readerScroll.scrollTo(0, 0);
                updateReaderRail();
            });
        } catch (Exception e) {
            readerBody.setText("读取文件失败：" + e.getMessage());
            readerPageInfo.setText("书架文件");
        }
    }

    private void changeLocalPage(int delta) {
        if (!showingLocalBook || localBook == null) return;
        if (delta < 0) {
            if (localPageIndex <= 0) return;
            localPageIndex--;
            loadLocalPage(localPageStarts.get(localPageIndex));
        } else {
            if (!localHasNext) return;
            long nextStart = localPageStarts.get(localPageIndex) + currentLocalPageBytes;
            if (localPageStarts.size() > localPageIndex + 1) {
                localPageIndex++;
            } else {
                localPageStarts.add(nextStart);
                localPageIndex++;
            }
            loadLocalPage(localPageStarts.get(localPageIndex));
        }
    }

    private long currentPageBytes() {
        // Page starts are advanced from the visible UTF-8 page length.
        String visible = readerBody == null ? "" : readerBody.getText().toString();
        try { return visible.getBytes("UTF-8").length; }
        catch (Exception e) { return visible.length(); }
    }

    private void skipFully(InputStream input, long count) throws Exception {
        long remaining = count;
        while (remaining > 0) {
            long skipped = input.skip(remaining);
            if (skipped <= 0) {
                if (input.read() < 0) break;
                skipped = 1;
            }
            remaining -= skipped;
        }
    }

    private TextView shelfTab(String label, boolean selected) {
        TextView tab = text(label, 13, INK, true);
        tab.setGravity(Gravity.CENTER);
        tab.setBackground(rounded(selected ? Color.rgb(225, 236, 229) : Color.TRANSPARENT,
                12, Color.TRANSPARENT, 0));
        return tab;
    }

    private TextView compactHeaderButton(String label) {
        TextView button = text(label, 13, Color.rgb(238, 239, 232), true);
        button.setGravity(Gravity.CENTER);
        button.setBackground(rounded(Color.rgb(37, 57, 61), 13, Color.rgb(65, 86, 88), 1));
        return button;
    }

    private TextView readerControl(String label) {
        TextView button = text(label, 12, INK, true);
        button.setGravity(Gravity.CENTER);
        button.setBackground(rounded(Color.rgb(235, 233, 225), 12, Color.rgb(216, 213, 204), 1));
        return button;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable rounded(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) d.setStroke(dp(strokeDp), strokeColor);
        return d;
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String cleanTitle(String value) {
        if (TextUtils.isEmpty(value)) return "小说";
        return value.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s+", " ").trim();
    }

    private String cleanIntro(String value) {
        if (TextUtils.isEmpty(value)) return "";
        return value.replace("\r", "").replace('\u00a0', ' ')
                .replaceAll("(?m)^\\s*简介\\s*[：:]?\\s*", "")
                .replaceAll("[\\t ]+", " ").trim();
    }

    private String cleanFileName(String value) {
        String raw = cleanTitle(value);
        StringBuilder safe = new StringBuilder();
        for (int index = 0; index < raw.length();) {
            int codePoint = raw.codePointAt(index);
            index += Character.charCount(codePoint);
            if (Character.isISOControl(codePoint) || "/\\:*?\"<>|".indexOf(codePoint) >= 0) safe.append('_');
            else safe.appendCodePoint(codePoint);
        }
        String s = safe.toString().replaceAll("[. ]+$", "").trim();
        int count = s.codePointCount(0, s.length());
        if (count > 48) s = s.substring(0, s.offsetByCodePoints(0, 48));
        return s.length() == 0 ? "小说" : s;
    }

    private boolean isSiteUrl(String url) {
        if (TextUtils.isEmpty(url)) return false;
        try {
            Uri uri = Uri.parse(url);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            int port = uri.getPort();
            return "https".equalsIgnoreCase(scheme) && (port == -1 || port == 443) &&
                    host != null && ("shu9999.com".equalsIgnoreCase(host) || "www.shu9999.com".equalsIgnoreCase(host));
        } catch (Exception e) {
            return false;
        }
    }

    private String decodeJsString(String result) {
        if (result == null || "null".equals(result)) return null;
        try {
            Object parsed = new JSONTokener(result).nextValue();
            return parsed instanceof String ? (String) parsed : String.valueOf(parsed);
        } catch (Exception e) {
            return null;
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        if (readerPanel != null && readerPanel.getVisibility() == View.VISIBLE) {
            hideReader();
        } else if (browser != null && browser.canGoBack()) {
            browser.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (browser != null) browser.onResume();
        if (crawler != null) crawler.onResume();
    }

    @Override
    protected void onPause() {
        if (browser != null) browser.onPause();
        if (crawler != null) crawler.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (downloading) finishDownload(true, "应用关闭，已保存部分内容");
        if (browser != null) {
            browser.stopLoading();
            browser.destroy();
            browser = null;
        }
        if (crawler != null) {
            crawler.stopLoading();
            crawler.destroy();
            crawler = null;
        }
        super.onDestroy();
    }

    private static final class BookSource {
        final String name;
        final String url;
        final String count;
        final String latest;
        BookSource(String name, String url, String count, String latest) {
            this.name = name;
            this.url = url;
            this.count = count;
            this.latest = latest;
        }
    }

    private static final class BookFile {
        final String displayName;
        final long size;
        final Uri uri;
        final File file;
        BookFile(String displayName, long size, Uri uri, File file) {
            this.displayName = displayName;
            this.size = size;
            this.uri = uri;
            this.file = file;
        }
    }

    private static final class DownloadResume {
        final DownloadCheckpointStore store;
        final Properties manifest;
        final String bookKey;
        final String sourceUrl;

        DownloadResume(DownloadCheckpointStore store, Properties manifest, String bookKey) {
            this.store = store;
            this.manifest = manifest;
            this.bookKey = bookKey == null ? "" : bookKey;
            this.sourceUrl = manifest.getProperty("sourceUrl", "");
        }
    }

    private static final class Bookmark {
        final String title;
        final String url;
        Bookmark(String title, String url) {
            this.title = title;
            this.url = url;
        }
    }
}
