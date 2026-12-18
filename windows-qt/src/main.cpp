// Wanna — versi Qt 6 WebEngine (pengganti WebView2/Tauri).
//
// Arsitektur:
// - Satu proses aplikasi + satu mesin Chromium bersama (Qt WebEngine).
//   Renderer per halaman tetap proses terpisah (model Chromium), tapi
//   browser/GPU/network process dibagi semua agent — beda WebView2 yang
//   menaruh environment sendiri per folder data.
// - Tiap agent punya QWebEngineProfile sendiri dengan storage persisten
//   di <AppData>/id.wannatalk/profiles-qt/<id>: cookie/localStorage/
//   sesi login terisolasi penuh antar agent. Sesi WebView2 lama TIDAK
//   bisa pindah (format beda) -> login sekali lagi tiap tab.
// - Shell lokal (tombol melayang, overlay daftar/Pengaturan, pop-out)
//   memakai frontend yang sama persis dengan versi Tauri, disajikan
//   lewat skema kustom wanna://app/... (origin stabil seperti
//   tauri.localhost, penting untuk Talk/Supabase). Halaman agent remote
//   tidak pernah diberi jembatan perintah.
// - State dibaca dari state.json yang sama dengan versi Tauri
//   (%APPDATA%/id.wannatalk/state.json): roster, tema, config Talk,
//   avatar, posisi tombol ikut pindah. Profil sesi tidak.
//
// Lisensi: Qt open source LGPLv3 + Chromium LGPLv2.1, dynamic linking
// (DLL Qt terpisah di folder install, bisa diganti pengguna).

#include <QApplication>
#include <QBuffer>
#include <QClipboard>
#include <QCryptographicHash>
#include <QDateTime>
#include <QDesktopServices>
#include <QDir>
#include <QFile>
#include <QFileDialog>
#include <QFileInfo>
#include <QGuiApplication>
#include <QIcon>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QKeyEvent>
#include <QMainWindow>
#include <QMenu>
#include <QAction>
#include <QContextMenuEvent>
#include <QMimeData>
#include <QMimeDatabase>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QBitmap>
#include <QChildEvent>
#include <QCursor>
#include <QGestureEvent>
#include <QGraphicsOpacityEffect>
#include <QHBoxLayout>
#include <QLabel>
#include <QNativeGestureEvent>
#include <QPinchGesture>
#include <QPointer>
#include <QPropertyAnimation>
#include <QPushButton>
#include <QSaveFile>
#include <QtMath>
#include <QWheelEvent>
#include <QMediaPlayer>
#include <QVideoWidget>
#include <QAudioOutput>
#include <QSlider>
#include <QVBoxLayout>
#include <QMouseEvent>
#include <QPainter>
#include <QPainterPath>
#include <QProcess>
#include <QRandomGenerator>
#include <QRegularExpression>
#include <QResizeEvent>
#include <QVersionNumber>
#include <QWebEngineHistory>
#include <QShortcut>
#include <QStackedWidget>
#include <QStandardPaths>
#include <QStyleHints>
#include <QSystemTrayIcon>
#include <QTimer>
#include <QUrl>
#include <QWebEngineDownloadRequest>
#include <QWebEnginePage>
#include <QWebEngineProfile>
#include <QWebEngineUrlRequestInterceptor>
#include <QWebEngineUrlRequestInfo>
#include <algorithm>
#include <mutex>
#include <QWebEngineScript>
#include <QWebEngineScriptCollection>
#include <QWebEngineSettings>
#include <QWebEngineUrlRequestJob>
#include <QWebEngineUrlScheme>
#include <QWebEngineUrlSchemeHandler>
#include <QWebEngineView>
#include <QWebEngineContextMenuRequest>

#ifdef Q_OS_WIN
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <shobjidl.h>
#endif

static const char *VERSION = "1.0.57";
static const char *MANIFEST_URL = "https://raw.githubusercontent.com/bywanOS/Wanna/main/windows-qt/manifest/qt-update.json";
static const char *DEFAULT_TALK_URL = "https://xxxx.supabase.co";

// ---------- tema (sama persis logic.rs THEMES/THEME_STYLES) ----------
struct ThemeDef { const char *name, *bg, *accent, *text, *muted, *surface, *onAccent; bool system; };
static const ThemeDef THEMES[] = {
    {"Hitam Merah", "#000000", "#e61b1b", "#ffffff", "#a8a8a8", "#141414", "#ffffff", false},
    {"Putih", "#ffffff", "#e61b1b", "#111111", "#666666", "#f0f0f0", "#ffffff", false},
    {"Kertas krem", "#f5efe0", "#c0392b", "#2b2118", "#7a6a58", "#ede3d0", "#ffffff", false},
    {"Samudra biru", "#06283d", "#29b6f6", "#ffffff", "#9cc4d8", "#0b3a56", "#06283d", false},
    {"Hutan hijau", "#0e2417", "#43a047", "#ffffff", "#a5c4ae", "#173a26", "#ffffff", false},
    {"Unggu", "#1e1033", "#9c4dff", "#ffffff", "#c3aee0", "#2c1a4a", "#ffffff", false},
    {"Pink", "#2b0f1e", "#ff5c9e", "#ffffff", "#e0aec4", "#3d1830", "#2b0f1e", false},
    {"Kuning", "#fff8e1", "#f9a825", "#2b2118", "#8a7a5a", "#fff0c2", "#2b2118", false},
    {"Abu", "#1c1c1e", "#9e9e9e", "#ffffff", "#b0b0b0", "#2c2c2e", "#111111", false},
    {"Ikuti sistem", "#000000", "#e61b1b", "#ffffff", "#a8a8a8", "#141414", "#ffffff", true},
};
static const char *THEME_STYLES[] = {"Wanna Talk", "Rounded", "Glass", "Modern", "Nebula", "Muse"};

static QJsonObject themeJson(const ThemeDef &t) {
    return {{"name", t.name}, {"bg", t.bg}, {"accent", t.accent}, {"text", t.text},
            {"muted", t.muted}, {"surface", t.surface}, {"onAccent", t.onAccent}};
}
static bool systemDark() {
    return QGuiApplication::styleHints()->colorScheme() != Qt::ColorScheme::Light;
}
static QJsonObject resolvedTheme(int index) {
    int i = qBound(0, index, 9);
    if (THEMES[i].system) {
        QJsonObject o = themeJson(THEMES[systemDark() ? 0 : 1]);
        o["name"] = THEMES[i].name;
        return o;
    }
    return themeJson(THEMES[i]);
}

// ---------- roster ----------
struct Account {
    QString id, name, role, shortRole, url, profile, service, email;
    bool custom = false;
};
static Account acc(const char *id, const char *name, const char *role, const char *shortRole,
                   const char *url, const char *profile, const char *service) {
    return {id, name, role, shortRole, url, profile, service, "", false};
}
static QList<Account> builtinAccounts(bool legacy) {
    QList<Account> talk = {acc("talk", "Grup / Talk", "", "",
                               "wanna://app/talk/index.html", "talk", "talk")};
    if (!legacy) {
        talk += {acc("muse", "Muse", "", "", "https://muse.ai", "muse", "muse"),
                 acc("crosswalk", "Crosswalk", "", "",
                     "https://crosswalk.to/me", "crosswalk", "crosswalk")};
        return talk;
    }
    talk += {acc("claude", "Claude", "", "", "https://claude.ai", "claude", "claude"),
             acc("chatgpt", "ChatGPT", "", "", "https://chatgpt.com", "chatgpt", "chatgpt"),
             acc("crosswalk", "Crosswalk", "", "",
                 "https://crosswalk.to/me#cw=wannabridge", "crosswalk", "crosswalk"),
             acc("gemini", "Gemini", "", "",
                 "https://gemini.google.com", "gemini", "gemini"),
             acc("whatsapp", "WhatsApp", "", "", "https://web.whatsapp.com", "whatsapp", "whatsapp")};
    return talk;
}
static QString serviceForUrl(const QString &url) {
    QString host = QUrl(url).host();
    const QPair<const char *, const char *> map[] = {
        {"muse.ai", "muse"}, {"claude.ai", "claude"}, {"chatgpt.com", "chatgpt"},
        {"gemini.google.com", "gemini"}, {"web.whatsapp.com", "whatsapp"},
        {"crosswalk.to", "crosswalk"}, {"perplexity.ai", "perplexity"}, {"grok.com", "grok"}};
    for (auto &p : map) if (host.contains(p.first)) return p.second;
    return "custom";
}
// Agent berbrand (bawaan/preset Claude/ChatGPT/Crosswalk/Gemini/
// WhatsApp/Perplexity/Grok/Talk) selalu ikon brand-nya; avatar
// otomatis warisan state Tauri tidak boleh menimpanya (ChatGPT
// pernah tampil logo mirip HeyGen, Gemini wordmark penuh).
// Pengecualian hanya avatar manual. Muse ikut berbrand
// (2026-12-09 01:23: avatar profil lingkaran di dalam
// tile kotak = dobel bentuk; tile brand Muse full-bleed satu
// bentuk seperti agent lain). Otomatis hanya agent kustom
// tanpa brand (service custom).
static bool autoAvatarAllowed(const Account &a) {
    return a.service == "custom";
}
// Tile brand resmi sebagai data URL untuk autosync Talk agent
// berbrand tanpa avatar manual (paritas APK brandAvatarDataUrl),
// supaya avatar Talk lama yang lingkaran ikut tertimpa tile
// full-bleed. Aset dari resource frontend tertanam.
static QString brandAvatarDataUrl(const Account &a) {
    static const QMap<QString, QString> files = {
        {"muse", "muse-icon-400x400.svg"},
        {"gemini", "gemini-icon-512x512.svg"},
        {"grok", "grok-icon-512x512.svg"}};
    auto it = files.find(a.service);
    if (it == files.end()) return QString();
    QFile f(":/frontend/assets/brand/" + it.value());
    if (!f.open(QIODevice::ReadOnly)) return QString();
    QByteArray bytes = f.readAll();
    if (bytes.isEmpty() || bytes.size() > 300000) return QString();
    return "data:image/svg+xml;base64," + bytes.toBase64();
}

// ---------- penyaji file frontend lokal (wanna://app/...) ----------
static QString frontendDir() {
    QString exeDir = QCoreApplication::applicationDirPath();
    for (const QString &cand : {exeDir + "/frontend", exeDir + "/../frontend",
                                QDir::currentPath() + "/frontend"}) {
        if (QFileInfo::exists(cand + "/overlay.html")) return QDir(cand).absolutePath();
    }
    return exeDir + "/frontend";
}
class LocalSchemeHandler : public QWebEngineUrlSchemeHandler {
public:
    explicit LocalSchemeHandler(QObject *parent = nullptr) : QWebEngineUrlSchemeHandler(parent) {}
    void requestStarted(QWebEngineUrlRequestJob *job) override {
        QString path = job->requestUrl().path();
        if (path.isEmpty() || path == "/") path = "/overlay.html";
        if (path.contains("..")) { job->fail(QWebEngineUrlRequestJob::UrlNotFound); return; }
        // Utama: resource tertanam di exe (:/frontend/...). Cadangan: disk.
        QString full = ":/frontend" + path;
        if (!QFileInfo::exists(full)) {
            full = QDir(frontendDir()).absoluteFilePath("." + path);
            if (!full.startsWith(frontendDir()) || !QFileInfo::exists(full)) {
                qWarning() << "wanna:// tidak ditemukan:" << path;
                job->fail(QWebEngineUrlRequestJob::UrlNotFound);
                return;
            }
        }
        auto *file = new QFile(full, job);
        if (!file->open(QIODevice::ReadOnly)) {
            job->fail(QWebEngineUrlRequestJob::RequestFailed);
            return;
        }
        QByteArray mime = QMimeDatabase().mimeTypeForFile(full).name().toUtf8();
        if (full.endsWith(".js")) mime = "text/javascript";
        if (full.endsWith(".css")) mime = "text/css";
        if (full.endsWith(".html")) mime = "text/html";
        job->reply(mime, file);
    }
};

// Tangkap URL request media di level jaringan: URL video Muse
// tidak ketemu dari DOM/performance (blob/tanpa ekstensi), tapi
// request jaringannya selalu lewat sini (2026-12-10).
class MediaInterceptor : public QWebEngineUrlRequestInterceptor {
public:
    std::function<void(const QUrl &)> onMedia;
    void interceptRequest(QWebEngineUrlRequestInfo &info) override {
        QUrl url = info.requestUrl();
        QString path = url.path().toLower();
        auto type = info.resourceType();
        logDiagnostic(info, url, path);
        // Bukti kuat saja: request media beneran, atau path (query
        // sudah tidak ikut di QUrl::path) berakhir .mp4/.webm.
        // Kata "media" di path TIDAK dipakai: font/ikon ketangkap.
        if (type == QWebEngineUrlRequestInfo::ResourceTypeMedia ||
            path.endsWith(".mp4") || path.endsWith(".webm")) {
            if (onMedia) onMedia(url);
        }
    }
private:
    static QString typeName(QWebEngineUrlRequestInfo::ResourceType t) {
        using RT = QWebEngineUrlRequestInfo;
        switch (t) {
        case RT::ResourceTypeMainFrame: return "main-frame";
        case RT::ResourceTypeSubFrame: return "sub-frame";
        case RT::ResourceTypeStylesheet: return "stylesheet";
        case RT::ResourceTypeScript: return "script";
        case RT::ResourceTypeImage: return "image";
        case RT::ResourceTypeFontResource: return "font";
        case RT::ResourceTypeSubResource: return "sub-resource";
        case RT::ResourceTypeObject: return "object";
        case RT::ResourceTypeMedia: return "media";
        case RT::ResourceTypeWorker: return "worker";
        case RT::ResourceTypeSharedWorker: return "shared-worker";
        case RT::ResourceTypePrefetch: return "prefetch";
        case RT::ResourceTypeFavicon: return "favicon";
        case RT::ResourceTypeXhr: return "xhr/fetch";
        case RT::ResourceTypePing: return "ping";
        case RT::ResourceTypeServiceWorker: return "service-worker";
        case RT::ResourceTypeCspReport: return "csp-report";
        case RT::ResourceTypePluginResource: return "plugin";
        default: return QString::number(int(t));
        }
    }
    // Diagnostik video (2026-12-10): thumbnail Videos loading terus,
    // interceptor tidak pernah kena. Catat request yang relevan saja
    // ke %TEMP%/wanna-video-requests.log. Query string TIDAK dicatat
    // (bisa berisi token); cuma waktu, tipe, host, path, first-party.
    static void logDiagnostic(QWebEngineUrlRequestInfo &info,
                              const QUrl &url, const QString &path) {
        QString host = url.host().toLower();
        bool pathHit = path.contains("video") || path.contains("media") ||
                       path.contains("mp4") || path.contains("webm") ||
                       path.contains("stream") || path.contains("thumb");
        bool typeHit = (info.resourceType() ==
                            QWebEngineUrlRequestInfo::ResourceTypeMedia ||
                        info.resourceType() ==
                            QWebEngineUrlRequestInfo::ResourceTypeXhr) &&
                       (host.contains("muse") || host.contains("meta") ||
                        host.contains("fbcdn"));
        // Gambar/GIF chat "Image not found" (2026-12-11): request
        // gambar dari CDN media ikut dicatat biar kelihatan apakah
        // img https-nya benar-benar jalan di jaringan atau mati
        // sebagai blob di halaman. Host muse.ai sendiri dilewati
        // (ikon statis membanjiri log), path media/thumb tetap
        // kena lewat pathHit di atas.
        if (info.resourceType() ==
                QWebEngineUrlRequestInfo::ResourceTypeImage &&
            (host.contains("meta") || host.contains("fbcdn")))
            typeHit = true;
        if (!pathHit && !typeHit) return;
        static std::mutex mutex;
        std::lock_guard<std::mutex> lock(mutex);
        QString logPath = QStandardPaths::writableLocation(
                              QStandardPaths::TempLocation) +
                          "/wanna-video-requests.log";
        QFile f(logPath);
        if (f.exists() && f.size() > 1024 * 1024) {
            // Rotasi: simpan ekor 256KB saja, jangan tumbuh tanpa batas.
            if (f.open(QIODevice::ReadOnly)) {
                f.seek(f.size() - 256 * 1024);
                QByteArray tail = f.readAll();
                f.close();
                if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
                    f.write(tail);
                    f.close();
                }
            }
        }
        if (!f.open(QIODevice::Append | QIODevice::Text)) return;
        QString cleanPath = url.path();
        cleanPath.replace('\n', ' ').replace('\r', ' ');
        QString line = QDateTime::currentDateTime().toString(Qt::ISODate) +
                       " type=" + typeName(info.resourceType()) +
                       " host=" + host + " path=" + cleanPath +
                       " firstParty=" +
                       info.firstPartyUrl().host().toLower() + "\n";
        f.write(line.toUtf8());
    }
};

// Halaman dengan tangkapan console untuk jembatan shell + sinyal agent.
class AgentPage : public QWebEnginePage {
public:
    using ConsoleFn = std::function<void(const QString &)>;
    ConsoleFn onConsole;
    std::function<QWebEnginePage *(QWebEnginePage::WebWindowType)> onCreateWindow;
    AgentPage(QWebEngineProfile *profile, QObject *parent = nullptr)
        : QWebEnginePage(profile, parent) {}
protected:
    void javaScriptConsoleMessage(JavaScriptConsoleMessageLevel, const QString &message,
                                  int, const QString &) override {
        if (onConsole) onConsole(message);
    }
    QWebEnginePage *createWindow(WebWindowType type) override {
        if (onCreateWindow) return onCreateWindow(type);
        return nullptr;
    }
    bool acceptNavigationRequest(const QUrl &url, NavigationType, bool) override {
        QString scheme = url.scheme();
        if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "blob" ||
            scheme == "wanna" || scheme == "data")
            return true;
        if (scheme == "mailto" || scheme == "tel" || scheme == "sms")
            QDesktopServices::openUrl(url);
        return false; // skema lain ditolak diam-diam, tidak ke OS
    }
};

// Clipboard JS mati secara default di Qt WebEngine (JavascriptCanAccessClipboard
// + JavascriptCanPaste = false) -> tombol Salin di halaman agent (Muse dll)
// gagal "Failed to copy to clipboard". Nyalakan di semua halaman; izin
// ClipboardReadWrite (Qt 6.8) juga di-grant di handler permission.
static void enableClipboard(QWebEnginePage *page) {
    auto *s = page->settings();
    s->setAttribute(QWebEngineSettings::JavascriptCanAccessClipboard, true);
    s->setAttribute(QWebEngineSettings::JavascriptCanPaste, true);
}

struct DownloadRec {
    QString accountId, filename, path, state;
    qint64 received = 0, total = 0, started = 0;
};


// View agent dengan menu klik kanan kustom: menu default Qt
// (panah hijau/biru, "View page source") jelek dan tidak ikut
// tema/bahasa app (2026-12-10 19:59 WIB). MainWindow yang
// membangun menunya (tema, bahasa, panel Unduhan ada di sana).
class AgentView : public QWebEngineView {
public:
    std::function<void(QWebEngineView *, const QPoint &)> onContextMenu;
    explicit AgentView(QWidget *parent = nullptr) : QWebEngineView(parent) {}
protected:
    void contextMenuEvent(QContextMenuEvent *event) override {
        if (onContextMenu) {
            onContextMenu(this, event->globalPos());
            event->accept();
            return;
        }
        QWebEngineView::contextMenuEvent(event);
    }
};

class MainWindow : public QMainWindow {
public:
    MainWindow() {
        setWindowTitle("Wanna");
        // Ikon jendela eksplisit di window ini juga, bukan cuma
        // warisan QApplication: taskbar membaca ikon window.
        setWindowIcon(QApplication::windowIcon());
        resize(1280, 800);
        loadState();
        stack_ = new QStackedWidget(this);
        setCentralWidget(stack_);
        tray_ = new QSystemTrayIcon(this);
        tray_->setIcon(windowIcon());
        tray_->setToolTip("Wanna");
        tray_->show();
        connect(tray_, &QSystemTrayIcon::messageClicked, this, [this] {
            show(); raise(); activateWindow();
            if (!lastNotifyId_.isEmpty()) switchAccount(lastNotifyId_);
        });
        makePdfToolbar();
        makeShellViews();
        // Hemat memori: tutup view agent tidak aktif >5 menit.
        auto *sweep = new QTimer(this);
        connect(sweep, &QTimer::timeout, this, &MainWindow::memorySweep);
        sweep->start(15000);
        for (int i = 1; i <= 9; i++) {
            auto *sc = new QShortcut(QKeySequence(QString("Ctrl+%1").arg(i)), this);
            connect(sc, &QShortcut::activated, this, [this, i] {
                auto roster = accounts();
                if (i - 1 < roster.size()) switchAccount(roster[i - 1].id);
            });
        }
        auto *settings = new QShortcut(QKeySequence("Ctrl+,"), this);
        connect(settings, &QShortcut::activated, this, [this] { toggleOverlay("settings"); });
        // Zoom agent aktif: Ctrl+plus/minus/0 (paritas Tauri).
        // Ctrl+= ikut karena tombol + tanpa Shift adalah =.
        for (const char *seq : {"Ctrl++", "Ctrl+=", "Ctrl+-", "Ctrl+0"}) {
            auto *sc = new QShortcut(QKeySequence(seq), this);
            QString key = seq;
            connect(sc, &QShortcut::activated, this, [this, key] {
                if (key.endsWith('0')) resetZoom(activeId_);
                else zoomStep(activeId_, key.endsWith('-') ? -1 : 1);
            });
        }
        switchAccount(activeId_, false);
        restoreBounds();
    }

protected:
    void resizeEvent(QResizeEvent *e) override {
        QMainWindow::resizeEvent(e);
        layoutShell();
        saveBoundsSoon();
    }
    void moveEvent(QMoveEvent *e) override {
        QMainWindow::moveEvent(e); layoutShell(); saveBoundsSoon();
    }
    // Shell top-level tidak ikut sembunyi sendiri: samakan dengan
    // jendela utama (minimize/tray), tampilkan lagi saat kembali.
    void hideEvent(QHideEvent *e) override {
        QMainWindow::hideEvent(e);
        for (auto *v : {buttonView_, overlayView_, popoutView_})
            if (v) v->hide();
    }
    void showEvent(QShowEvent *e) override {
        QMainWindow::showEvent(e);
        layoutShell();
        if (buttonView_) buttonView_->show();
        if (overlayView_ && !overlayKind_.isEmpty()) overlayView_->show();
    }
    void changeEvent(QEvent *e) override {
        QMainWindow::changeEvent(e);
        if (e->type() == QEvent::WindowStateChange) {
            if (isMinimized()) {
                for (auto *v : {overlayView_, popoutView_})
                    if (v) v->hide();
            } else {
                layoutShell();
                if (buttonView_) buttonView_->show();
                if (overlayView_ && !overlayKind_.isEmpty()) overlayView_->show();
            }
        }
    }
    void closeEvent(QCloseEvent *e) override { saveState(); QMainWindow::closeEvent(e); }

private:
    // ----- state (state.json sama dengan versi Tauri) -----
    QString dataDir() {
        QString base = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
        // AppDataLocation Qt = %APPDATA%/Wanna/Wanna; state Tauri di
        // %APPDATA%/id.wannatalk. Pakai folder Tauri supaya roster/tema/
        // config Talk/avatar ikut pindah tanpa migrasi.
        QString roaming = QFileInfo(base).absolutePath(); // .../Roaming/Wanna
        return QFileInfo(roaming).absolutePath() + "/id.wannatalk";
    }
    QString statePath() { return dataDir() + "/state.json"; }
    QString profilesDir() { return dataDir() + "/profiles-qt"; }

    QJsonObject state_;           // isi state.json apa adanya (field asing dipertahankan)
    QString activeId_ = "muse";
    bool activeChanged_ = false; // switch eksplisit sesi ini
    QString overlayKind_;         // "", "agents", "settings", "downloads"
    QStackedWidget *stack_ = nullptr;
    QSystemTrayIcon *tray_ = nullptr;
    QMap<QString, QWebEngineView *> views_;
    QMap<QString, QWebEngineProfile *> profiles_;
    QMap<QString, qint64> lastUsed_;
    QMap<QString, DownloadRec> downloads_;
    QSet<QString> dismissedDownloads_; qint64 lastDownloadPopout_=0;
    int downloadSeq_ = 0; qint64 lastDownloadPush_ = 0;
    QString lastNotifyId_;
    QWebEngineView *buttonView_ = nullptr, *overlayView_ = nullptr, *popoutView_ = nullptr;
    double pageBgLum_ = -1; // 0..1000 latar halaman aktif, -1 belum tahu
    QWebEngineProfile *shellProfile_ = nullptr; // satu profil untuk semua shell lokal
    QJsonObject pendingPopout_;                  // payload popout sebelum halamannya siap
    QTimer *popoutTimer_ = nullptr, *boundsTimer_ = nullptr;
    // Zoom per agent + toolbar PDF / pill persen (lihat seksi zoom).
    QSet<QString> pdfAgents_;
    QSet<QString> pendingVideoUrls_;
    QMap<QString, QUrl> lastMediaUrl_;
    // Rakit file blob dari halaman (WANNA_BLOB_* per chunk).
    struct BlobTransfer {
        QFile *file = nullptr;
        QString path, kind, filename, accountId, downloadId;
        qint64 total = 0, received = 0;
        int nextSeq = 0;
    };
    QMap<QString, BlobTransfer> blobTransfers_;
    QSet<QString> canvasZoomAgents_;
    // Kursor di atas canvas/iframe (Space, panel PDF): Ctrl+scroll
    // diteruskan ke halaman. Di luar itu (preview gambar chat)
    // app yang zoom, halaman tidak nge-zoom dari wheel.
    // Dilaporkan hook JS WANNA_ZOOM_TARGET, default teruskan
    // sampai laporan pertama datang.
    QSet<QString> zoomPassAgents_;
    QWidget *pdfToolbar_ = nullptr;
    QPushButton *zoomOutBtn_ = nullptr, *zoomInBtn_ = nullptr, *zoomFitBtn_ = nullptr;
    QPushButton *zoomPercentBtn_ = nullptr;
    QGraphicsOpacityEffect *toolbarOpacity_ = nullptr;
    QPropertyAnimation *toolbarFade_ = nullptr;
    QTimer *zoomSaveTimer_ = nullptr, *zoomPillTimer_ = nullptr;
    QString toolbarStyleSig_;
    bool panning_ = false;
    QPoint panLast_;
    QPointer<QWidget> panTarget_;
    double lastPinchScale_ = 1.0;
    const QEvent *lastZoomEvent_ = nullptr;
    quint64 lastZoomEventTs_ = 0;
    qint64 lastZoomKeyMs_ = 0;
    qint64 lastZoomEventMs_ = 0;
    QJsonObject updateManifest_;
    QNetworkAccessManager net_;

    void loadState() {
        QFile f(statePath());
        bool existed = f.exists();
        if (existed && f.open(QIODevice::ReadOnly))
            state_ = QJsonDocument::fromJson(f.readAll()).object();
        if (!state_.contains("builtin_ids")) {
            state_["legacy_roster"] = existed;
            QJsonArray ids;
            for (auto &a : builtinAccounts(existed)) ids.append(a.id);
            state_["builtin_ids"] = ids;
        }
        activeId_ = state_["active_id"].toString("muse");
        auto roster = accounts();
        bool ok = false;
        for (auto &a : roster) ok |= (a.id == activeId_);
        if (!ok && !roster.isEmpty()) activeId_ = roster.first().id;
        // Bersihkan auto-avatar lama agent berbrand dari state
        // warisan supaya ikon langsung benar sesudah update.
        QJsonObject autoAvatars = state_["account_auto_avatars"].toObject();
        bool pruned = false;
        for (auto &a : roster) {
            if (!autoAvatarAllowed(a) && autoAvatars.contains(a.id)) {
                autoAvatars.remove(a.id);
                pruned = true;
            }
        }
        if (pruned) {
            state_["account_auto_avatars"] = autoAvatars;
            saveState();
        }
        // Riwayat unduhan panel Unduhan: yang masih "progress" saat
        // app ditutup tidak akan lanjut, tandai gagal.
        for (auto v : state_["downloads"].toArray()) {
            QJsonObject o = v.toObject();
            QString id = o["id"].toString();
            if (id.isEmpty()) continue;
            DownloadRec rec;
            rec.accountId = o["accountId"].toString();
            rec.filename = o["filename"].toString();
            rec.path = o["path"].toString();
            rec.state = o["state"].toString() == "done" ? "done" : "failed";
            rec.received = qint64(o["received"].toDouble());
            rec.total = qint64(o["total"].toDouble());
            rec.started = qint64(o["started"].toDouble());
            downloads_[id] = rec;
            downloadSeq_ = qMax(downloadSeq_, id.mid(2).toInt());
        }
    }
    void saveState() {
        // Instance kedua/basi (autostart, sisa installer) tidak
        // boleh menimpa agent terakhir pilihan instance yang
        // dipakai: active_id disk dipertahankan kecuali sesi ini
        // memang switch eksplisit (2026-12-11 23:14 WIB:
        // close dari akun beda, buka lagi ke agent terakhir yang aktif).
        if (activeChanged_) {
            state_["active_id"] = activeId_;
        } else {
            QFile cur(statePath());
            if (cur.open(QIODevice::ReadOnly)) {
                QString disk = QJsonDocument::fromJson(cur.readAll())
                    .object()["active_id"].toString();
                if (!disk.isEmpty()) state_["active_id"] = disk;
                else state_["active_id"] = activeId_;
            } else {
                state_["active_id"] = activeId_;
            }
        }
        QDir().mkpath(dataDir());
        // Tulis atomik: dua instance menulis bersamaan tidak
        // menghasilkan state.json korup/kosong (load kosong =
        // roster+agent aktif balik default).
        QSaveFile f(statePath());
        if (f.open(QIODevice::WriteOnly)) {
            f.write(QJsonDocument(state_).toJson(QJsonDocument::Indented));
            f.commit();
        }
    }
    QList<Account> accounts() {
        bool legacy = state_["legacy_roster"].toBool();
        QSet<QString> wanted;
        for (auto v : state_["builtin_ids"].toArray()) wanted.insert(v.toString());
        QJsonObject names = state_["account_names"].toObject();
        // Keterangan opsional per agent (account_notes): default
        // kosong = daftar bersih tanpa label. Label bawaan lama
        // tidak lagi ditampilkan; hanya yang diisi pengguna.
        QJsonObject notes = state_["account_notes"].toObject();
        QJsonObject emails = state_["account_emails"].toObject();
        QSet<QString> hidden;
        for (auto v : state_["hidden_builtin"].toArray()) hidden.insert(v.toString());
        QList<Account> out;
        for (auto a : builtinAccounts(legacy)) {
            if (!wanted.isEmpty() && !wanted.contains(a.id) && a.id != "talk") continue;
            if (hidden.contains(a.id)) continue;
            if (names.contains(a.id)) a.name = names[a.id].toString();
            a.role = a.shortRole = notes[a.id].toString().trimmed().left(40);
            a.email = emails[a.id].toString().trimmed().left(80);
            out.append(a);
        }
        for (auto v : state_["custom_accounts"].toArray()) {
            QJsonObject c = v.toObject();
            Account a;
            a.id = c["id"].toString(); a.name = c["name"].toString();
            a.url = c["url"].toString(); a.profile = a.id;
            a.service = c["service"].toString();
            if (a.service.isEmpty() || a.service == "custom") a.service = serviceForUrl(a.url);
            a.role = a.shortRole = notes.contains(a.id)
                ? notes[a.id].toString().trimmed().left(40)
                : c["note"].toString().trimmed().left(40);
            a.email = emails[a.id].toString().trimmed().left(80);
            a.custom = true;
            if (!a.id.isEmpty()) out.append(a);
        }
        // Urutan hasil drag (account_order, id terlihat + tersembunyi):
        // yang dikenal ikut urutan itu, yang baru di akhir stabil.
        QMap<QString, int> order;
        QJsonArray saved = state_["account_order"].toArray();
        for (int i = 0; i < saved.size(); i++) order[saved[i].toString()] = i;
        if (!order.isEmpty())
            std::stable_sort(out.begin(), out.end(), [&](const Account &x, const Account &y) {
                return order.value(x.id, 100000) < order.value(y.id, 100000);
            });
        // Daftar tidak boleh kosong: semua tersembunyi/rusak -> Talk balik.
        if (out.isEmpty()) {
            for (auto a : builtinAccounts(legacy))
                if (a.id == "talk") { out.append(a); break; }
        }
        return out;
    }
    // Bawaan yang sedang disembunyikan (buat daftar tambah lagi di +).
    QJsonArray hiddenBuiltins() {
        bool legacy = state_["legacy_roster"].toBool();
        QSet<QString> hidden;
        for (auto v : state_["hidden_builtin"].toArray()) hidden.insert(v.toString());
        QJsonObject names = state_["account_names"].toObject();
        QJsonArray out;
        for (auto a : builtinAccounts(legacy)) {
            if (!hidden.contains(a.id)) continue;
            if (names.contains(a.id)) a.name = names[a.id].toString();
            out.append(QJsonObject{{"id", a.id}, {"name", a.name},
                                   {"service", a.service}});
        }
        return out;
    }
    Account findAccount(const QString &id) {
        for (auto &a : accounts()) if (a.id == id) return a;
        return {};
    }

    // ----- profil & view agent -----
    QWebEngineProfile *profileFor(const Account &a) {
        if (profiles_.contains(a.id)) return profiles_[a.id];
        auto *profile = new QWebEngineProfile("wanna-" + a.id, this);
        QString dir = profilesDir() + "/" + a.profile;
        QDir().mkpath(dir);
        profile->setPersistentStoragePath(dir);
        profile->setCachePath(dir + "/cache");
        profile->setPersistentCookiesPolicy(QWebEngineProfile::ForcePersistentCookies);
        // WhatsApp Web menolak UA bawaan QtWebEngine (kebaca Chrome
        // lama: "works with Google Chrome 100+ ... update Chrome").
        // Profil WhatsApp saja yang UA desktop Chrome mutakhir;
        // agent lain UA bawaan. Versi dicek 2026-12-08: Chrome
        // stable 158. Samakan dengan APK + Tauri.
        if (a.service == "whatsapp" || a.url.contains("web.whatsapp.com"))
            profile->setHttpUserAgent(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                "AppleWebKit/537.36 (KHTML, like Gecko) "
                "Chrome/158.0.0.0 Safari/537.36");
        profile->installUrlSchemeHandler("wanna", new LocalSchemeHandler(profile));
        auto *mediaIx = new MediaInterceptor();
        mediaIx->onMedia = [this, id = a.id](const QUrl &u) {
            // Catat saja URL media terakhir; JANGAN unduh + putar
            // otomatis tiap halaman minta video. Video avatar di
            // profil ikut ke-load di sini, dan putar otomatis
            // itulah yang bikin jendela video nongol tiap buka
            // profil (2026-12-13). Putar hanya pas pengguna klik:
            // WANNA_PLAY_VIDEO, atau fallback niat-tidak-ketemu
            // di handleDiagConsole yang memakai URL tercatat ini.
            lastMediaUrl_[id] = u;
        };
        profile->setUrlRequestInterceptor(mediaIx);
        if (a.id != "talk") installBlobCapture(profile);
        connect(profile, &QWebEngineProfile::downloadRequested, this,
                [this, id = a.id](QWebEngineDownloadRequest *dl) { onDownload(id, dl); });
        profiles_[a.id] = profile;
        return profile;
    }
    QString talkLaunchUrl() {
        int style = qBound(0, state_["theme_style"].toInt(), 5);
        int color = qBound(0, state_["theme"].toInt(), 9);
        QString url = state_["talk_url"].toString(DEFAULT_TALK_URL);
        QString key = state_["talk_anon_key"].toString().trimmed();
        bool valid = url.startsWith("https://") && QUrl(url).host().endsWith(".supabase.co") &&
                     !key.isEmpty() && !key.contains(' ') &&
                     !key.startsWith("sb_secret_") && !key.contains("service_role");
        if (!valid)
            return QString("wanna://app/talk/index.html#themeStyle=%1&theme=%2&lang=%3").arg(style).arg(color).arg(state_["language"].toString("id")=="en"?"en":"id");
        QJsonObject payload{{"url", url}, {"anonKey", key}, {"themeStyle", style}, {"theme", color}, {"lang", state_["language"].toString("id")=="en"?"en":"id"}};
        // Autosync foto profil ke Talk (paritas Tauri talk_avatars +
        // Android talkAvatarsFragment; port Qt sebelumnya tidak
        // mengirim ini, jadi semua foto profil di Talk kosong).
        // Peta nama akun -> avatar efektif (manual menang atas
        // otomatis); Talk mencocokkan nama ke anggotanya, meng-upload
        // data URL ke bucket talk-avatars, lalu menyimpan URL-nya.
        QJsonObject manualAvatars = state_["account_avatars"].toObject();
        QJsonObject autoAvatars = state_["account_auto_avatars"].toObject();
        QJsonObject avatars;
        for (const Account &a : accounts()) {
            if (a.id == "talk") continue;
            QString data;
            if (manualAvatars.contains(a.id))
                data = manualAvatars[a.id].toString();
            else if (autoAvatarAllowed(a) && autoAvatars.contains(a.id))
                data = autoAvatars[a.id].toObject()["data_url"].toString();
            else
                data = brandAvatarDataUrl(a);
            // Batas sama Android: data URL > ~400 KB tidak dikirim
            // lewat fragment (Talk menerima maks 2 MB, fragment URL
            // harus tetap wajar).
            if (data.startsWith("data:image/") && data.size() <= 400000)
                avatars[a.name] = data;
        }
        if (!avatars.isEmpty()) payload["avatars"] = avatars;
        QString b64 = QJsonDocument(payload).toJson(QJsonDocument::Compact).toBase64(
            QByteArray::Base64UrlEncoding | QByteArray::OmitTrailingEquals);
        return "wanna://app/talk/index.html#wanna-talk-config=" + b64;
    }
    QWebEngineView *ensureView(const Account &a) {
        if (views_.contains(a.id)) return views_[a.id];
        auto *view = new AgentView(this);
        view->onContextMenu = [this](QWebEngineView *v, const QPoint &pos) {
            showContextMenu(v, pos);
        };
        auto *page = new AgentPage(profileFor(a), view);
        view->setPage(page);
        enableClipboard(page);
        // Talk lokal boleh minta salin native (fallback navigator.clipboard);
        // halaman agent remote TIDAK diberi jalur perintah ini.
        if (a.id == "talk")
            page->onConsole = [this](const QString &msg) { onTalkConsole(msg); };
        else
            page->onConsole = [this, id = a.id](const QString &msg) {
                // Video MP4/H.264: Qt WebEngine open-source tidak
                // membawa codec proprietary, video hitam di halaman.
                // Tombol suntikan mengirim URL video ke sini; file
                // diunduh lewat sesi profil agent (cookie ikut) lalu
                // diputar pemutar native di dalam app (Media
                // Foundation Windows yang decode H.264/AAC), bukan
                // dilempar ke browser eksternal (2026-12-09).
                if (msg.startsWith("WANNA_ZOOM_TARGET:")) {
                    if (msg.endsWith(":canvas"))
                        zoomPassAgents_.insert(id);
                    else
                        zoomPassAgents_.remove(id);
                    return;
                }
                if (handleDiagConsole(id, msg)) return;
                if (handleBlobConsole(id, msg)) return;
                const QString mark = "WANNA_PLAY_VIDEO:";
                if (!msg.startsWith(mark)) return;
                QUrl url(msg.mid(mark.size()));
                if (url.scheme() != "https" && url.scheme() != "http")
                    url = lastMediaUrl_.value(id);
                if (url.scheme() != "https" && url.scheme() != "http") return;
                writeVideoDiag(id, "play-video-url host=" + url.host() +
                                       " path=" + url.path());
                pendingVideoUrls_.insert(url.toString());
                if (QWebEngineView *v = views_.value(id))
                    v->page()->download(url);
            };
        auto *s = page->settings();
        s->setAttribute(QWebEngineSettings::JavascriptCanOpenWindows, true);
        s->setAttribute(QWebEngineSettings::LocalContentCanAccessRemoteUrls, a.id == "talk");
        s->setAttribute(QWebEngineSettings::ScreenCaptureEnabled, true);
        // Viewer PDF internal Chromium: zoom/scroll dokumen dipegang
        // viewer-nya sendiri, bukan zoomFactor halaman.
        s->setAttribute(QWebEngineSettings::PdfViewerEnabled, true);
        s->setAttribute(QWebEngineSettings::PlaybackRequiresUserGesture, false);
        s->setAttribute(QWebEngineSettings::PluginsEnabled, true);
        page->onCreateWindow = [this, a](QWebEnginePage::WebWindowType) {
            if (state_["open_links_external"].toBool(false)) {
                auto *tmp = new AgentPage(profileFor(a), this); enableClipboard(tmp);
                connect(tmp, &QWebEnginePage::urlChanged, this, [this,tmp,a](const QUrl&u){
                    if(u.isEmpty()||u.scheme()=="about") return;
                    QString host=u.host(), ah=QUrl(a.url).host();
                    bool login = host.contains("accounts.google")||host.contains("login")||host.contains("auth");
                    if (host==ah||host.endsWith("."+ah)||login) { switchAccount(a.id); if(views_.contains(a.id)) views_[a.id]->load(u); }
                    else QDesktopServices::openUrl(u);
                    tmp->deleteLater();
                });
                return static_cast<QWebEnginePage*>(tmp);
            }
            // Popup (login/OAuth) di jendela sendiri, profil/sesi sama.
            auto *win = new QMainWindow();
            win->setAttribute(Qt::WA_DeleteOnClose);
            win->resize(520, 720);
            auto *popup = new AgentView(win);
            popup->onContextMenu = [this](QWebEngineView *v, const QPoint &pos) {
                showContextMenu(v, pos);
            };
            auto *ppage = new AgentPage(profileFor(a), popup);
            enableClipboard(ppage);
            popup->setPage(ppage);
            win->setCentralWidget(popup);
            win->show();
            return static_cast<QWebEnginePage *>(ppage);
        };
        connect(page, &QWebEnginePage::featurePermissionRequested, this,
                [page](const QUrl &, QWebEnginePage::Feature feature) {
                    bool grant = feature == QWebEnginePage::ClipboardReadWrite ||
                                 feature == QWebEnginePage::MediaAudioCapture ||
                                 feature == QWebEnginePage::MediaVideoCapture ||
                                 feature == QWebEnginePage::MediaAudioVideoCapture ||
                                 feature == QWebEnginePage::DesktopVideoCapture ||
                                 feature == QWebEnginePage::DesktopAudioVideoCapture;
                    page->setFeaturePermission(
                        page->url(), feature,
                        grant ? QWebEnginePage::PermissionGrantedByUser
                              : QWebEnginePage::PermissionDeniedByUser);
                });
        connect(view, &QWebEngineView::titleChanged, this,
                [this, id = a.id](const QString &title) { onTitle(id, title); });
        connect(view, &QWebEngineView::loadStarted, this, [this] { pushState(); });
        connect(view, &QWebEngineView::loadFinished, this, [this, id = a.id, view](bool ok) {
            qInfo() << "loadFinished" << id << ok;
            updatePdfDetection(id, view->url());
            zoomPassAgents_.insert(id);
            probePdfContentType(id);
            if (id != "talk") injectVideoFallback(view);
            if (id == activeId_) probePageBgLum();
            pushState();
        });
        connect(page, &QWebEnginePage::renderProcessTerminated, this,
                [view, id = a.id](QWebEnginePage::RenderProcessTerminationStatus st, int code) {
                    qWarning() << "renderer mati" << id << int(st) << code << "— muat ulang";
                    QTimer::singleShot(1000, view, [view] { view->reload(); });
                });
        views_[a.id] = view;
        stack_->addWidget(view);
        // Zoom persisten per agent: state.json "zoom" map id->faktor
        // double, format sama Tauri (1.0 = 100%).
        view->setZoomFactor(savedZoom(a.id));
        installZoomFilters(view);
        // Child native bisa lahir beberapa frame sesudah view dibuat;
        // ChildAdded menangani yang lahir belakangan, retry ini jaring
        // pengaman kalau child lahir tanpa ChildAdded ke view.
        QPointer<QWebEngineView> guard(view);
        for (int ms : {0, 250})
            QTimer::singleShot(ms, this, [this, guard] {
                if (guard) installZoomFilters(guard);
            });
        connect(view, &QWebEngineView::urlChanged, this,
                [this, id = a.id](const QUrl &url) { updatePdfDetection(id, url); });
        view->load(QUrl(a.id == "talk" ? talkLaunchUrl() : a.url));
        return view;
    }

    // ----- tangkap video blob dari halaman -----
    // Log jaringan membuktikan file video Muse tidak pernah jadi
    // request media/mp4: ia lahir sebagai blob di halaman, jadi
    // interceptor tidak akan pernah kena (2026-12-11).
    // frontend/blob-video.js dipasang sejak DocumentCreation
    // (hook URL.createObjectURL + klik anchor download/tombol
    // unduh), isi blob dialirkan chunk base64 96 KB lewat console
    // WANNA_BLOB_*; di sini dirakit ke file lalu diputar pemutar
    // native yang sama. Blob bukan video disimpan sebagai unduhan
    // biasa supaya salah klasifikasi tidak berujung player kosong.
    static QString blobVideoScript() {
        static QString cached;
        if (cached.isEmpty()) {
            QFile f(":/frontend/blob-video.js");
            if (f.open(QIODevice::ReadOnly | QIODevice::Text))
                cached = QString::fromUtf8(f.readAll());
        }
        return cached;
    }
    void installBlobCapture(QWebEngineProfile *profile) {
        QString js = blobVideoScript();
        if (js.isEmpty()) return;
        QWebEngineScript script;
        script.setName("wanna-blob-video");
        script.setSourceCode(js);
        script.setInjectionPoint(QWebEngineScript::DocumentCreation);
        script.setWorldId(QWebEngineScript::MainWorld);
        // Subframe ikut: preview file/galeri Muse bisa hidup di
        // iframe, level 1 cuma frame atas dan tidak pernah kena.
        script.setRunsOnSubFrames(true);
        profile->scripts()->insert(script);
    }
    // Diagnostik video level 2: kejadian di halaman (fetch/XHR
    // video, MediaSource, blob dibuat, klik unduh/play) dikirim
    // JS sebagai WANNA_DIAG:<persen-encoding> dan ditulis ke
    // %TEMP%/wanna-video-diag.log. JS sudah membuang query
    // string URL (token); di sini baris disanitasi + dipotong
    // dan log dirotasi 1 MB -> ekor 256 KB, pola sama log
    // request interceptor.
    static void writeVideoDiag(const QString &accountId,
                               const QString &line) {
        static std::mutex mutex;
        std::lock_guard<std::mutex> lock(mutex);
        QString logPath = QStandardPaths::writableLocation(
                              QStandardPaths::TempLocation) +
                          "/wanna-video-diag.log";
        QFile f(logPath);
        if (f.exists() && f.size() > 1024 * 1024) {
            if (f.open(QIODevice::ReadOnly)) {
                f.seek(f.size() - 256 * 1024);
                QByteArray tail = f.readAll();
                f.close();
                if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
                    f.write(tail);
                    f.close();
                }
            }
        }
        if (!f.open(QIODevice::Append | QIODevice::Text)) return;
        QString clean = line.left(600);
        clean.replace('\n', ' ').replace('\r', ' ');
        f.write((QDateTime::currentDateTime().toString(Qt::ISODate) +
                 " [" + accountId + "] " + clean + "\n").toUtf8());
    }
    bool handleDiagConsole(const QString &accountId,
                           const QString &msg) {
        const QString mark = "WANNA_DIAG:";
        if (!msg.startsWith(mark)) return false;
        QString text = QUrl::fromPercentEncoding(
                                      msg.mid(mark.size()).toUtf8());
        writeVideoDiag(accountId, text);
        // Klik play tapi JS tidak menemukan video apa pun (elemen
        // di luar jangkauan observer; terbukti 2026-12-13 17:13:
        // 'niat-tidak-ketemu klik-play'). Putar URL media terakhir
        // yang dicegat interceptor untuk akun ini — jadi video
        // pesan tetap bisa diputar walau JS-nya tidak melihatnya,
        // tanpa mengembalikan putar otomatis tiap halaman load.
        if (text.startsWith("niat-tidak-ketemu klik-play") ||
            text.startsWith("niat-tidak-ketemu klik-video") ||
            text.startsWith("niat-tidak-ketemu klik-kartu-video")) {
            QUrl u = lastMediaUrl_.value(accountId);
            if (u.scheme() == "https" || u.scheme() == "http") {
                writeVideoDiag(accountId, "niat-fallback-play host=" +
                               u.host() + " path=" + u.path());
                pendingVideoUrls_.insert(u.toString());
                if (QWebEngineView *v = views_.value(accountId))
                    v->page()->download(u);
            }
        }
        return true;
    }
    void abortBlobTransfer(const QString &id, bool failed) {
        auto it = blobTransfers_.find(id);
        if (it == blobTransfers_.end()) return;
        BlobTransfer tr = it.value();
        blobTransfers_.erase(it);
        if (tr.file) { tr.file->close(); delete tr.file; }
        QFile::remove(tr.path);
        if (!tr.downloadId.isEmpty() && downloads_.contains(tr.downloadId)) {
            downloads_[tr.downloadId].state = failed ? "failed" : "done";
            persistDownloads();
            pushState();
        }
    }
    bool handleBlobConsole(const QString &accountId, const QString &msg) {
        if (!msg.startsWith("WANNA_BLOB_")) return false;
        QStringList parts = msg.split(':');
        const QString verb = parts.value(0);
        const QString id = parts.value(1);
        static const QRegularExpression idRe("^bv[0-9]+$");
        if (!idRe.match(id).hasMatch()) return true;

        if (verb == "WANNA_BLOB_START" && parts.size() == 6) {
            QString kind = parts[2];
            qint64 total = parts[3].toLongLong();
            QString mime = parts[4].toLower();
            QString name = QFileInfo(QUrl::fromPercentEncoding(
                parts[5].toUtf8())).fileName();
            if (blobTransfers_.contains(id)) abortBlobTransfer(id, true);
            if ((kind != "video" && kind != "file") ||
                total <= 0 || total > (2LL << 30))
                return true;
            name.replace(QRegularExpression("[<>:\"/\\\\|?*\\x00-\\x1f]"), "_");
            if (name.trimmed().isEmpty())
                name = kind == "video" ? "video.mp4" : "unduhan";
            if (kind == "video") {
                QString suf = QFileInfo(name).suffix().toLower();
                if (suf != "mp4" && suf != "mov" && suf != "m4v" &&
                    suf != "webm" && suf != "mkv")
                    name += mime.contains("webm") ? ".webm"
                            : mime.contains("quicktime") ? ".mov" : ".mp4";
            }
            QString dir = kind == "video"
                ? QStandardPaths::writableLocation(
                      QStandardPaths::TempLocation) + "/wanna-video"
                : downloadDir();
            QDir().mkpath(dir);
            QString fileName = kind == "video"
                ? QString("blob-%1-%2").arg(++downloadSeq_).arg(name)
                : name;
            QString target = dir + "/" + fileName;
            for (int i = 1; QFileInfo::exists(target); i++) {
                QFileInfo fi(fileName);
                target = QString("%1/%2 (%3).%4").arg(dir)
                    .arg(fi.completeBaseName()).arg(i).arg(fi.suffix());
            }
            auto *file = new QFile(target, this);
            if (!file->open(QIODevice::WriteOnly | QIODevice::Truncate)) {
                delete file;
                return true;
            }
            BlobTransfer tr;
            tr.file = file; tr.path = target; tr.kind = kind;
            tr.filename = QFileInfo(target).fileName();
            tr.accountId = accountId; tr.total = total;
            if (kind == "file") {
                tr.downloadId = QString("dl%1").arg(++downloadSeq_);
                downloads_[tr.downloadId] = {
                    accountId, tr.filename, target, "progress", 0, total,
                    QDateTime::currentMSecsSinceEpoch()};
                persistDownloads();
                pushState();
            }
            blobTransfers_[id] = tr;
            writeVideoDiag(accountId, "blob-start kind=" + kind +
                                          " mime=" + mime + " total=" +
                                          QString::number(total) +
                                          " nama=" + tr.filename);
            // Chunk macet (halaman ditutup di tengah) tidak boleh
            // meninggalkan file setengah + entri menggantung.
            QTimer::singleShot(10 * 60 * 1000, this, [this, id] {
                abortBlobTransfer(id, true);
            });
            return true;
        }

        auto it = blobTransfers_.find(id);
        if (verb == "WANNA_BLOB_ERROR") {
            writeVideoDiag(accountId, "blob-error " +
                QUrl::fromPercentEncoding(parts.value(2).toUtf8()));
            qWarning() << "blob video gagal" << id
                       << QUrl::fromPercentEncoding(parts.value(2).toUtf8());
            abortBlobTransfer(id, true);
            return true;
        }
        if (it == blobTransfers_.end()) return true;

        if (verb == "WANNA_BLOB_CHUNK" && parts.size() == 4) {
            int seq = parts[2].toInt();
            auto decoded = QByteArray::fromBase64Encoding(
                parts[3].toLatin1(),
                QByteArray::AbortOnBase64DecodingErrors);
            if (seq != it->nextSeq || !decoded ||
                decoded.decoded.isEmpty() ||
                it->received + decoded.decoded.size() > it->total ||
                it->file->write(decoded.decoded) != decoded.decoded.size()) {
                abortBlobTransfer(id, true);
                return true;
            }
            it->received += decoded.decoded.size();
            it->nextSeq++;
            if (!it->downloadId.isEmpty() &&
                downloads_.contains(it->downloadId))
                downloads_[it->downloadId].received = it->received;
            return true;
        }

        if (verb == "WANNA_BLOB_DONE") {
            BlobTransfer tr = it.value();
            blobTransfers_.erase(it);
            tr.file->close();
            delete tr.file;
            if (tr.received != tr.total || tr.received <= 1024) {
                QFile::remove(tr.path);
                if (!tr.downloadId.isEmpty() &&
                    downloads_.contains(tr.downloadId)) {
                    downloads_[tr.downloadId].state = "failed";
                    persistDownloads();
                    pushState();
                }
                return true;
            }
            writeVideoDiag(tr.accountId, "blob-done kind=" + tr.kind +
                                             " diterima=" +
                                             QString::number(tr.received) +
                                             " path=" + tr.path);
            if (tr.kind == "video") {
                openNativePlayer(tr.path);
            } else if (!tr.downloadId.isEmpty() &&
                       downloads_.contains(tr.downloadId)) {
                downloads_[tr.downloadId].state = "done";
                downloads_[tr.downloadId].received = tr.received;
                persistDownloads();
                pushState();
            }
            return true;
        }
        return true;
    }
    void injectVideoFallback(QWebEngineView *view) {
        // Hanya muncul kalau halaman punya <video> dan engine ini
        // memang tidak bisa MP4/H.264. Ikon play + label (tidak
        // universal), pojok kanan bawah, tidak menghalangi konten.
        // Jaring pengaman: script blob normalnya sudah terpasang
        // sejak DocumentCreation, ini menutup halaman yang lahir
        // sebelum profilnya dipasangi script.
        view->page()->runJavaScript(blobVideoScript());
        view->page()->runJavaScript(R"JS(
(function(){
  if (window.__wannaVideoFallback) return;
  var probe = document.createElement('video');
  if (probe.canPlayType('video/mp4; codecs="avc1.42E01E, mp4a.40.2"')) return;
  window.__wannaVideoFallback = true;
  function findSrc(){
    var src = '';
    var vids = document.querySelectorAll('video');
    for (var i = 0; i < vids.length && !src; i++) {
      var cand = vids[i].currentSrc || vids[i].src ||
        (vids[i].querySelector('source') || {}).src || '';
      if (/^https?:/.test(cand)) src = cand;
    }
    if (!src && performance.getEntriesByType) {
      var entries = performance.getEntriesByType('resource');
      for (var k = entries.length - 1; k >= 0 && !src; k--) {
        var n = entries[k].name;
        if (/\.(mp4|mov|m4v|webm)(\?|#|$)/i.test(n) ||
            (/(video|media)/i.test(n) &&
             !/\.(js|css|png|jpe?g|svg|woff2?)(\?|#|$)/i.test(n) &&
             entries[k].initiatorType === 'video'))
          src = n;
      }
    }
    return src;
  }
  function findBlobSrc(){
    var vids = document.querySelectorAll('video');
    for (var i = 0; i < vids.length; i++) {
      var cand = vids[i].currentSrc || vids[i].src ||
        (vids[i].querySelector('source') || {}).src || '';
      if (/^blob:/.test(cand)) return cand;
    }
    return '';
  }
  function playSrc(src){
    if (/^blob:/.test(src) && window.__wannaSendBlobVideo)
      return window.__wannaSendBlobVideo(src, 'video.mp4');
    console.log('WANNA_PLAY_VIDEO:' + src);
    return true;
  }
  // Kartu video Muse baru jadi <video> sesudah diklik lalu
  // fullscreen hitam (codec tidak ada) dan tombol suntikan
  // tertutup fullscreen. Tangkap fullscreen video: keluar,
  // kirim URL ke pemutar native (2026-12-09 19:34).
  document.addEventListener('fullscreenchange', function(){
    var fs = document.fullscreenElement;
    if (!fs) return;
    var vid = fs.tagName === 'VIDEO' ? fs : fs.querySelector('video');
    if (!vid) return;
    var tries = 0;
    var iv = setInterval(function(){
      var src = findSrc() || findBlobSrc();
      if (src || ++tries > 20) {
        clearInterval(iv);
        if (src) {
          if (document.exitFullscreen) document.exitFullscreen();
          playSrc(src);
        }
      }
    }, 150);
  });
  function scan(){
    var vids = document.querySelectorAll('video');
    var btn = document.getElementById('wanna-video-fallback');
    var card = document.querySelector(
      '[class*="video" i], [data-testid*="video" i]');
    if (!vids.length && !card) { if (btn) btn.remove(); return; }
    if (btn) return;
    btn = document.createElement('button');
    btn.id = 'wanna-video-fallback';
    btn.textContent = '\u25B6 Putar video';
    btn.title = 'Putar video ini di pemutar bawaan Wanna';
    btn.style.cssText = 'position:fixed;right:14px;bottom:14px;z-index:2147483647;' +
      'background:#111;color:#fff;border:1px solid #444;border-radius:999px;' +
      'padding:8px 14px;font:600 13px system-ui;cursor:pointer;opacity:.92';
    btn.onclick = function(){
      var src = findBlobSrc() || findSrc();
      if (src) {
        btn.textContent = 'Mengunduh video\u2026';
        playSrc(src);
        setTimeout(function(){
          btn.textContent = '\u25B6 Putar video';
        }, 8000);
      } else {
        btn.textContent = 'Video tidak ketemu';
        setTimeout(function(){
          btn.textContent = '\u25B6 Putar video';
        }, 3000);
      }
    };
    document.body.appendChild(btn);
  }
  document.addEventListener('click', function(ev){
    var t = ev.target;
    if (!t || !t.closest) return;
    if (!t.closest('video, [class*="video" i], [data-testid*="video" i]'))
      return;
    var tries = 0;
    var iv = setInterval(function(){
      var src = findBlobSrc() || findSrc();
      if (src || ++tries > 30) {
        clearInterval(iv);
        if (src) playSrc(src);
        else console.log('WANNA_PLAY_VIDEO:');
      }
    }, 200);
  }, true);
  new MutationObserver(scan).observe(document.documentElement,
    {childList:true, subtree:true});
  scan();
})();
)JS");
    }
    void closeView(const QString &id) {
        if (!views_.contains(id) || id == activeId_) return;
        auto *view = views_.take(id);
        pdfAgents_.remove(id);
        stack_->removeWidget(view);
        view->deleteLater(); // profil/sesi tetap di disk
        pushState();
    }
    void memorySweep() {
        if (!state_["memory_saver"].toBool(true)) return;
        qint64 now = QDateTime::currentSecsSinceEpoch();
        for (auto id : views_.keys())
            // Talk dikecualikan: view mati = pesan masuk tidak ada
            // yang menandai unread, dot tidak pernah nyala.
            if (id != activeId_ && id != "talk" &&
                now - lastUsed_.value(id, now) > 90) closeView(id);
    }
    void switchAccount(const QString &id, bool userSwitch = true) {
        Account a = findAccount(id);
        if (a.id.isEmpty()) return;
        if (userSwitch) activeChanged_ = true;
        lastUsed_[activeId_] = QDateTime::currentSecsSinceEpoch();
        activeId_ = id;
        lastUsed_[id] = QDateTime::currentSecsSinceEpoch();
        QJsonArray unread = state_["unread"].toArray();
        QJsonArray kept;
        for (auto v : unread) if (v.toString() != id) kept.append(v);
        state_["unread"] = kept;
        stack_->setCurrentWidget(ensureView(a));
        for (auto it = views_.cbegin(); it != views_.cend(); ++it)
            it.value()->page()->runJavaScript(
                it.key() == id ? "window.__wannaActive=true"
                               : "window.__wannaActive=false");
        if (id == "talk" && views_.contains("talk"))
            views_["talk"]->page()->runJavaScript(
                "document.title='Wanna · Ruang Agent'");
        if (!pdfAgents_.contains(id) && zoomPillTimer_) {
            zoomPillTimer_->stop();
            toolbarFade_->stop();
            toolbarOpacity_->setOpacity(1.0);
        }
        probePageBgLum();
        layoutShell();
        saveState();
        pushState();
    }
    void onTitle(const QString &id, const QString &title) {
        // Sinyal belum-dibaca sederhana: judul "(n) ..." saat tidak aktif.
        if (!state_["notifications"].toBool(true)) return;
        if (id == activeId_ && isActiveWindow()) return;
        static const QRegularExpression re(
            "^\\((\\d+|•|●)\\)|^[•●]|\\(\\d+\\s+new\\)");
        if (!re.match(title).hasMatch()) return;
        QJsonArray unread = state_["unread"].toArray();
        for (auto v : unread) if (v.toString() == id) return;
        unread.append(id);
        state_["unread"] = unread;
        Account a = findAccount(id);
        lastNotifyId_ = id;
        if (!isActiveWindow())
            tray_->showMessage(a.name, "Ada pesan baru", QSystemTrayIcon::Information, 5000);
        showPopout(a, "Ada pesan baru", QJsonValue::Null);
        saveState();
        pushState();
    }

    // ----- shell lokal: tombol melayang, overlay, pop-out -----
    // Satu profil bersama untuk button/overlay/popout: halaman lokal
    // seasal (wanna://app) bisa berbagi proses renderer, tidak tiga
    // profil tiga renderer seperti sebelumnya. Console bridge tetap
    // per-view karena tiap view punya AgentPage sendiri.
    QWebEngineProfile *shellProfile() {
        if (!shellProfile_) {
            shellProfile_ = new QWebEngineProfile("wanna-shell", this);
            shellProfile_->installUrlSchemeHandler("wanna", new LocalSchemeHandler(shellProfile_));
        }
        return shellProfile_;
    }
    QWebEngineView *makeShellView(const QString &page, bool opaque = false) {
        auto *view = new QWebEngineView(this);
        view->setContextMenuPolicy(Qt::NoContextMenu);
        auto *p = new AgentPage(shellProfile(), view);
        enableClipboard(p);
        // Semua permukaan shell transparan: panel CSS opaque yang
        // menggambar bentuk rounded-nya sendiri (body transparan).
        // View opaque #111116 + mask saja terbukti gagal di Settings
        // tema terang (2026-12-08 23:16 WIB): child native
        // WebEngine lahir sesudah show dan tidak kena mask, sudut
        // hitam nyembul di luar panel. Blur panel shell sudah mati
        // (styles.css shell-window), jadi tidak ada kaca tembus.
        Q_UNUSED(opaque);
        // Child HWND di Windows TIDAK alpha-blend dengan sibling di
        // bawahnya: WA_TranslucentBackground + page transparan di
        // child widget tetap melukis kotak opaque, sudut panel
        // rounded jadi kotak (verdict 2026-12-09 04:16 WIB,
        // overlay Agent tema terang). Shell harus jendela top-level
        // frameless supaya DWM mengomposit alpha-nya; Qt::Tool
        // menahannya dari taskbar. Mask panel tetap dipasang
        // sebagai pengaman bentuk.
        view->setWindowFlags(Qt::Tool | Qt::FramelessWindowHint
                             | Qt::NoDropShadowWindowHint);
        p->setBackgroundColor(Qt::transparent);
        view->setPage(p);
        view->setAttribute(Qt::WA_TranslucentBackground);
        view->setAttribute(Qt::WA_OpaquePaintEvent, false);
        view->setStyleSheet("background: transparent;");
        p->onConsole = [this, view](const QString &msg) { onShellConsole(view, msg); };
        view->load(QUrl("wanna://app/" + page + ".html"));
        return view;
    }
    // Overlay/popout dibuat malas saat pertama dibuka: renderer-nya
    // tidak hidup sejak startup kalau belum pernah dipakai.
    QWebEngineView *ensureOverlay() {
        if (!overlayView_) {
            overlayView_ = makeShellView("overlay", true);
            overlayView_->hide();
            // Event pertama bisa terkirim sebelum JS siap; ulang sesudah load.
            connect(overlayView_, &QWebEngineView::loadFinished, this, [this](bool ok) {
                schedulePanelMask(overlayView_);
                if (!ok || overlayKind_.isEmpty()) return;
                emitTo(overlayView_, "overlay-kind", overlayKind_);
                pushState();
            });
            layoutShell();
        }
        return overlayView_;
    }
    QWebEngineView *ensurePopout() {
        if (!popoutView_) {
            popoutView_ = makeShellView("popout", true);
            popoutView_->hide();
            connect(popoutView_, &QWebEngineView::loadFinished, this, [this](bool ok) {
                schedulePanelMask(popoutView_);
                if (!ok || !popoutView_->isVisible() || pendingPopout_.isEmpty()) return;
                emitTo(popoutView_, "popout", pendingPopout_);
                pushState();
            });
            layoutShell();
        }
        return popoutView_;
    }
    void hidePopout() {
        if (popoutView_) popoutView_->hide();
        if (popoutTimer_) popoutTimer_->stop();
    }
    void makeShellViews() {
        // Tombol W melayang = satu-satunya W (1.0.53, keputusan 
        // 2026-12-15): tampil di semua page termasuk Talk; W header
        // Talk dihapus (bukan tombol, bukan logo) supaya tidak ada
        // W kedua. Opsi 2 (1.0.51) dicabut.
        buttonView_ = makeShellView("button");
        popoutTimer_ = new QTimer(this);
        popoutTimer_->setSingleShot(true);
        connect(popoutTimer_, &QTimer::timeout, this, [this] { hidePopout(); });
        // Auto-hide overlay/popout = klik di luar + Esc (
        // 2026-12-10 23:03), BUKAN kursor pergi: hover-leave lama
        // nutup panel selagi ngetik kalau kursor parkir di luar.
        qApp->installEventFilter(this);
        auto *lumTimer = new QTimer(this);
        connect(lumTimer, &QTimer::timeout, this, [this] { probePageBgLum(); probePdfContentType(activeId_); });
        lumTimer->start(2000);
        layoutShell();
        if (isVisible()) buttonView_->show();
    }
    QPoint buttonPos() {
        QJsonArray pos = state_["button_pos"].toArray();
        if (pos.size() == 2) return {pos[0].toInt(), pos[1].toInt()};
        return {16, 16};
    }
    int panelRadius() { static const int r[]={0,24,28,28,28,12}; return r[qBound(0,state_["theme_style"].toInt(),5)]; }
    void applyPanelMask(QWidget *v) {
        int r=panelRadius();
        // Mask harus kena view DAN semua child native-nya: render
        // widget WebEngine adalah HWND anak sendiri, mask di view
        // saja tidak memotong lukisannya di Windows — sudut kotak
        // hitam (#111116) nyembul di luar panel rounded
        // (screenshot 2026-12-08 19:42 WIB).
        QList<QWidget*> targets{v};
        targets += v->findChildren<QWidget*>();
        if (r<=0 || v->width()<=0) {
            for (QWidget *t : targets) t->clearMask();
            return;
        }
        for (QWidget *t : targets) {
            if (t->width()<=0 || t->height()<=0) continue;
            // Child digeser relatif view: mask rounded yang sama,
            // digeser balik supaya lengkungnya persis panel.
            QPoint off = t->mapTo(v, QPoint(0,0));
            qreal dpr = t->devicePixelRatioF();
            QBitmap bm(QSize(qRound(t->width()*dpr), qRound(t->height()*dpr)));
            bm.setDevicePixelRatio(dpr); bm.fill(Qt::color0);
            QPainter pt(&bm); pt.setRenderHint(QPainter::Antialiasing);
            pt.setBrush(Qt::color1); pt.setPen(Qt::NoPen);
            pt.drawRoundedRect(QRect(-off, v->size()), r, r); pt.end();
            t->setMask(bm);
        }
    }
    // Child native WebEngine bisa lahir beberapa frame sesudah
    // show/load: pasang mask sekarang + ulangi singkat sesudahnya.
    void schedulePanelMask(QWidget *v) {
        if (!v) return;
        applyPanelMask(v);
        for (int ms : {0, 50, 250, 600, 1200})
            QTimer::singleShot(ms, this, [this, v] {
                if (v == overlayView_ || v == popoutView_) applyPanelMask(v);
            });
    }
    bool cursorInShell() {
        QPoint c=QCursor::pos(); // shell top-level: geometri global
        return (buttonView_ && buttonView_->isVisible() && buttonView_->geometry().contains(c))
            || (overlayView_ && overlayView_->isVisible() && overlayView_->geometry().contains(c))
            || (popoutView_ && popoutView_->isVisible() && popoutView_->geometry().contains(c));
    }
    bool eventFilter(QObject *o, QEvent *e) override {
        if (handleZoomEvent(o, e)) return true;
        // Child native WebEngine baru lahir sesudah load/show:
        // pasang ulang mask panel tiap overlay/popout tampil atau
        // berubah ukuran, supaya sudutnya selalu ikut rounded.
        if (e->type()==QEvent::Show || e->type()==QEvent::Resize
            || e->type()==QEvent::ChildAdded) {
            for (QWidget *panel : {static_cast<QWidget*>(overlayView_),
                                   static_cast<QWidget*>(popoutView_)}) {
                if (panel && (o == panel || panel->isAncestorOf(
                        qobject_cast<QWidget*>(o))))
                    schedulePanelMask(panel);
            }
        }
        if (e->type()==QEvent::MouseButtonPress &&
            (!overlayKind_.isEmpty() || (popoutView_ && popoutView_->isVisible()))) {
            if (!cursorInShell()) { closeOverlay(); hidePopout(); }
        }
        // Klik di app lain / desktop: tidak ada MouseButtonPress
        // yang sampai ke app ini, tandanya jendela kehilangan
        // aktivasi. Cek sesaat sesudahnya: kalau yang aktif bukan
        // jendela kita dan bukan dialog modal/popup menu kita
        // (picker folder/avatar, QMenu klik kanan), panel nutup.
        if (e->type()==QEvent::WindowDeactivate &&
            (!overlayKind_.isEmpty() ||
             (popoutView_ && popoutView_->isVisible()))) {
            QTimer::singleShot(0, this, [this] {
                if (QApplication::activeModalWidget() ||
                    QApplication::activePopupWidget()) return;
                QWidget *aw = QApplication::activeWindow();
                if (aw == this || aw == buttonView_ ||
                    aw == overlayView_ || aw == popoutView_) return;
                closeOverlay(); hidePopout();
            });
        }
        return QMainWindow::eventFilter(o,e);
    }
    void layoutShell() {
        // Jangkar posisi panel = posisi tombol W melayang (button_pos
        // tersimpan). Tombol tampil di semua page (1.0.53) — satu W,
        // yang melayang; W header Talk sudah dihapus.
        QPoint bp = buttonPos();
        bp.setX(qBound(0, bp.x(), qMax(0, width() - 56)));
        bp.setY(qBound(0, bp.y(), qMax(0, height() - 56)));
        QPoint org = mapToGlobal(QPoint(0, 0));
        if (buttonView_) {
            buttonView_->setGeometry(org.x() + bp.x(), org.y() + bp.y(), 56, 56);
            if (isVisible() && !isMinimized()) buttonView_->show();
            buttonView_->raise();
        }
        layoutPdfToolbar(); // di bawah overlay/popout yang di-raise sesudah ini
        if (overlayView_) {
            // Lebar panel overlay 320 (dulu 420, 2026-12-15): email terpanjang
        // "anjaysekunjayani@gmail.com" (~166px di 12.5px) masih muat di
        // ruang teks ~174px (320 - padding/border/tile/gap/key).
        int ow = qMin(320, width() - 16), oh = qMin(640, height() - 16);
            overlayView_->setGeometry(org.x() + qBound(8, bp.x(), qMax(8, width() - ow - 8)),
                                      org.y() + qBound(8, bp.y() + 60, qMax(8, height() - oh - 8)), ow, oh);
            overlayView_->raise(); schedulePanelMask(overlayView_);
        }
        if (popoutView_) {
            popoutView_->setGeometry(org.x() + qBound(8, bp.x(), qMax(8, width() - 348)),
                                     org.y() + qBound(8, bp.y() + 60, qMax(8, height() - 100)), 340, 92);
            popoutView_->raise(); schedulePanelMask(popoutView_);
        }
    }

    // --- Parser mini SVG -> QPainterPath (QtSvg tidak dilink) --------
    // Menerjemahkan elemen/path SVG (data verbatim Lucide 24 dari
    // frontend/icons.js) ke QPainterPath. Mendukung path (M L H V C S
    // Q T A Z, absolut + relatif), rect (rx/ry), circle, polyline,
    // line. Arc (A) dikonversi ke kubik Bezier (spek SVG 1.1 F.6)
    // supaya tidak tergantung konvensi sudut arcTo Qt.
    static bool svgReadNumber(const QString &s, int &i, double &out) {
        while (i < s.length() && (s[i] == QLatin1Char(' ') || s[i] == QLatin1Char(',')
                                  || s[i] == QLatin1Char('\t') || s[i] == QLatin1Char('\n')
                                  || s[i] == QLatin1Char('\r'))) ++i;
        if (i >= s.length()) return false;
        const int start = i;
        if (s[i] == QLatin1Char('+') || s[i] == QLatin1Char('-')) ++i;
        bool anyDigit = false, seenDot = false, seenExp = false;
        while (i < s.length()) {
            const QChar c = s[i];
            if (c.isDigit()) { anyDigit = true; ++i; continue; }
            if (c == QLatin1Char('.') && !seenDot && !seenExp) { seenDot = true; ++i; continue; }
            if ((c == QLatin1Char('e') || c == QLatin1Char('E')) && anyDigit && !seenExp) {
                seenExp = true; ++i;
                if (i < s.length() && (s[i] == QLatin1Char('+') || s[i] == QLatin1Char('-'))) ++i;
                continue;
            }
            break;
        }
        if (!anyDigit) return false;
        bool ok = false;
        out = s.mid(start, i - start).toDouble(&ok);
        return ok;
    }
    // Busur elips endpoint -> kubik Bezier (spek SVG 1.1 F.6.5).
    static void svgArcTo(QPainterPath &path, double x1, double y1,
                         double rx, double ry, double phiDeg,
                         bool largeArc, bool sweep,
                         double x2, double y2) {
        if (x1 == x2 && y1 == y2) return; // titik sama = busur dilewati
        if (rx == 0.0 || ry == 0.0) { path.lineTo(x2, y2); return; }
        rx = qAbs(rx); ry = qAbs(ry);
        constexpr double kPi = 3.14159265358979323846;
        const double phi = phiDeg * kPi / 180.0;
        const double cosPhi = qCos(phi), sinPhi = qSin(phi);
        const double dx2 = (x1 - x2) / 2.0, dy2 = (y1 - y2) / 2.0;
        const double x1p = cosPhi * dx2 + sinPhi * dy2;
        const double y1p = -sinPhi * dx2 + cosPhi * dy2;
        const double lam = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
        if (lam > 1.0) { const double s = qSqrt(lam); rx *= s; ry *= s; }
        const double sign = (largeArc != sweep) ? 1.0 : -1.0;
        const double num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p;
        const double den = rx * rx * y1p * y1p + ry * ry * x1p * x1p;
        const double co = sign * qSqrt(qMax(0.0, num / den));
        const double cxp = co * rx * y1p / ry;
        const double cyp = -co * ry * x1p / rx;
        const double cx = cosPhi * cxp - sinPhi * cyp + (x1 + x2) / 2.0;
        const double cy = sinPhi * cxp + cosPhi * cyp + (y1 + y2) / 2.0;
        auto angleBetween = [](double ux, double uy, double vx, double vy) {
            return qAtan2(ux * vy - uy * vx, ux * vx + uy * vy);
        };
        const double theta1 = angleBetween(1.0, 0.0, (x1p - cxp) / rx, (y1p - cyp) / ry);
        double dTheta = angleBetween((x1p - cxp) / rx, (y1p - cyp) / ry,
                                     (-x1p - cxp) / rx, (-y1p - cyp) / ry);
        if (!sweep && dTheta > 0.0) dTheta -= 2.0 * kPi;
        if (sweep && dTheta < 0.0) dTheta += 2.0 * kPi;
        const int n = qMax(1, (int)qCeil(qAbs(dTheta) / (kPi / 2.0)));
        const double step = dTheta / n;
        auto pointAt = [&](double t) {
            const double ct = qCos(t), st = qSin(t);
            return QPointF(cx + rx * ct * cosPhi - ry * st * sinPhi,
                           cy + rx * ct * sinPhi + ry * st * cosPhi);
        };
        auto derivAt = [&](double t) {
            const double ct = qCos(t), st = qSin(t);
            return QPointF(-rx * st * cosPhi - ry * ct * sinPhi,
                           -rx * st * sinPhi + ry * ct * cosPhi);
        };
        double t = theta1;
        for (int k = 0; k < n; ++k) {
            const double t2 = t + step;
            const double b = (4.0 / 3.0) * qTan((t2 - t) / 4.0);
            path.cubicTo(pointAt(t) + b * derivAt(t),
                         pointAt(t2) - b * derivAt(t2), pointAt(t2));
            t = t2;
        }
    }
    static QPainterPath svgPathData(const QString &d) {
        QPainterPath path;
        int i = 0;
        const int n = d.length();
        QChar cmd; // null = belum ada perintah (default QChar null, jangan = 0: MSVC tolak int->QChar)
        double cx = 0, cy = 0, sx = 0, sy = 0; // posisi + awal subpath
        double px = 0, py = 0; // kontrol kubik sebelumnya (untuk S)
        double qx = 0, qy = 0; // kontrol kuadrat sebelumnya (untuk T)
        QChar prevCmd;
        auto num = [&](double &v) { return svgReadNumber(d, i, v); };
        while (true) {
            while (i < n && (d[i] == QLatin1Char(' ') || d[i] == QLatin1Char(',')
                             || d[i] == QLatin1Char('\t') || d[i] == QLatin1Char('\n')
                             || d[i] == QLatin1Char('\r'))) ++i;
            if (i >= n) break;
            if (d[i].isLetter()) { cmd = d[i]; ++i; }
            else if (cmd.isNull()) break; // data tanpa perintah
            const bool rel = cmd.isLower();
            const QChar c = cmd.toUpper();
            if (c == QLatin1Char('M')) {
                double x, y;
                if (!num(x) || !num(y)) break;
                if (rel) { x += cx; y += cy; }
                path.moveTo(x, y); cx = sx = x; cy = sy = y;
                cmd = rel ? QLatin1Char('l') : QLatin1Char('L'); // pasangan berikut = garis
                prevCmd = QLatin1Char('M');
            } else if (c == QLatin1Char('L')) {
                double x, y; bool any = false;
                while (num(x) && num(y)) {
                    if (rel) { x += cx; y += cy; }
                    path.lineTo(x, y); cx = x; cy = y; any = true;
                }
                if (!any) break;
                prevCmd = QLatin1Char('L');
            } else if (c == QLatin1Char('H')) {
                double x; bool any = false;
                while (num(x)) { if (rel) x += cx; path.lineTo(x, cy); cx = x; any = true; }
                if (!any) break;
                prevCmd = QLatin1Char('H');
            } else if (c == QLatin1Char('V')) {
                double y; bool any = false;
                while (num(y)) { if (rel) y += cy; path.lineTo(cx, y); cy = y; any = true; }
                if (!any) break;
                prevCmd = QLatin1Char('V');
            } else if (c == QLatin1Char('C')) {
                double x1, y1, x2, y2, x, y; bool any = false;
                while (num(x1) && num(y1) && num(x2) && num(y2) && num(x) && num(y)) {
                    if (rel) { x1 += cx; y1 += cy; x2 += cx; y2 += cy; x += cx; y += cy; }
                    path.cubicTo(x1, y1, x2, y2, x, y);
                    px = x2; py = y2; cx = x; cy = y; any = true;
                }
                if (!any) break;
                prevCmd = QLatin1Char('C');
            } else if (c == QLatin1Char('S')) {
                double x2, y2, x, y; bool any = false;
                while (num(x2) && num(y2) && num(x) && num(y)) {
                    double x1 = cx, y1 = cy;
                    if (prevCmd == QLatin1Char('C') || prevCmd == QLatin1Char('S')) {
                        x1 = 2 * cx - px; y1 = 2 * cy - py;
                    }
                    if (rel) { x2 += cx; y2 += cy; x += cx; y += cy; }
                    path.cubicTo(x1, y1, x2, y2, x, y);
                    px = x2; py = y2; cx = x; cy = y; any = true;
                }
                if (!any) break;
                prevCmd = QLatin1Char('S');
            } else if (c == QLatin1Char('Q')) {
                double x1, y1, x, y; bool any = false;
                while (num(x1) && num(y1) && num(x) && num(y)) {
                    if (rel) { x1 += cx; y1 += cy; x += cx; y += cy; }
                    path.quadTo(x1, y1, x, y);
                    qx = x1; qy = y1; cx = x; cy = y; any = true;
                }
                if (!any) break;
                prevCmd = QLatin1Char('Q');
            } else if (c == QLatin1Char('T')) {
                double x, y; bool any = false;
                while (num(x) && num(y)) {
                    double x1 = cx, y1 = cy;
                    if (prevCmd == QLatin1Char('Q') || prevCmd == QLatin1Char('T')) {
                        x1 = 2 * cx - qx; y1 = 2 * cy - qy;
                    }
                    if (rel) { x += cx; y += cy; }
                    path.quadTo(x1, y1, x, y);
                    qx = x1; qy = y1; cx = x; cy = y; any = true;
                }
                if (!any) break;
                prevCmd = QLatin1Char('T');
            } else if (c == QLatin1Char('A')) {
                double rx, ry, rot, laf, sf, x, y; bool any = false;
                while (num(rx) && num(ry) && num(rot) && num(laf) && num(sf) && num(x) && num(y)) {
                    if (rel) { x += cx; y += cy; }
                    svgArcTo(path, cx, cy, rx, ry, rot, laf != 0.0, sf != 0.0, x, y);
                    cx = x; cy = y; any = true;
                }
                if (!any) break;
                prevCmd = QLatin1Char('A');
            } else if (c == QLatin1Char('Z')) {
                path.closeSubpath();
                cx = sx; cy = sy;
                prevCmd = QLatin1Char('Z');
            } else break;
        }
        return path;
    }
    static QString svgAttrStr(const QString &tag, const char *name) {
        const QString key = QLatin1Char(' ') + QString::fromLatin1(name) + QLatin1Char('=');
        const int at = tag.indexOf(key);
        if (at < 0) return {};
        int i = at + key.length();
        while (i < tag.length() && tag[i] == QLatin1Char(' ')) ++i;
        if (i >= tag.length()) return {};
        const QChar q = tag[i];
        if (q != QLatin1Char('"') && q != QLatin1Char('\'')) return {};
        const int end = tag.indexOf(q, i + 1);
        if (end < 0) return {};
        return tag.mid(i + 1, end - i - 1);
    }
    static double svgAttr(const QString &tag, const char *name, double def) {
        bool ok = false;
        const double v = svgAttrStr(tag, name).toDouble(&ok);
        return ok ? v : def;
    }
    static QPainterPath svgIconFragment(const QString &frag) {
        QPainterPath out;
        int i = 0;
        while (true) {
            const int lt = frag.indexOf(QLatin1Char('<'), i);
            if (lt < 0) break;
            const int gt = frag.indexOf(QLatin1Char('>'), lt);
            if (gt < 0) break;
            const QString tag = frag.mid(lt + 1, gt - lt - 1).trimmed();
            i = gt + 1;
            if (tag.startsWith(QLatin1String("path"))) {
                const QString d = svgAttrStr(tag, "d");
                if (!d.isEmpty()) out.addPath(svgPathData(d));
            } else if (tag.startsWith(QLatin1String("rect"))) {
                const double x = svgAttr(tag, "x", 0), y = svgAttr(tag, "y", 0);
                const double w = svgAttr(tag, "width", 0), h = svgAttr(tag, "height", 0);
                const double rx = svgAttr(tag, "rx", 0), ry = svgAttr(tag, "ry", rx);
                if (w > 0 && h > 0) out.addRoundedRect(QRectF(x, y, w, h), rx, ry);
            } else if (tag.startsWith(QLatin1String("circle"))) {
                const double cx = svgAttr(tag, "cx", 0), cy = svgAttr(tag, "cy", 0);
                const double r = svgAttr(tag, "r", 0);
                if (r > 0) out.addEllipse(QPointF(cx, cy), r, r);
            } else if (tag.startsWith(QLatin1String("polyline"))) {
                const QString pts = svgAttrStr(tag, "points");
                int k = 0; double x, y; bool first = true;
                QPainterPath pl;
                while (svgReadNumber(pts, k, x) && svgReadNumber(pts, k, y)) {
                    if (first) { pl.moveTo(x, y); first = false; }
                    else pl.lineTo(x, y);
                }
                out.addPath(pl);
            } else if (tag.startsWith(QLatin1String("line"))) {
                const double x1 = svgAttr(tag, "x1", 0), y1 = svgAttr(tag, "y1", 0);
                const double x2 = svgAttr(tag, "x2", 0), y2 = svgAttr(tag, "y2", 0);
                QPainterPath ln; ln.moveTo(x1, y1); ln.lineTo(x2, y2);
                out.addPath(ln);
            }
            // Elemen lain diabaikan: ikon Lucide menu tidak memakainya.
        }
        return out;
    }
    QIcon menuIcon(const QString &name, const QColor &color, int style) {
        static const double strokes[] = {1.8, 2.0, 1.5, 2.2, 1.8, 1.5};
        QPixmap pm(48, 48);
        pm.fill(Qt::transparent);
        QPainter pt(&pm);
        pt.setRenderHint(QPainter::Antialiasing);
        pt.scale(2, 2); // koordinat ikon 24px library
        style = qBound(0, style, 5);
        pt.setPen(QPen(color, strokes[style], Qt::SolidLine,
                       style == 0 ? Qt::SquareCap : Qt::RoundCap,
                       style == 0 ? Qt::MiterJoin : Qt::RoundJoin));
        pt.setBrush(Qt::NoBrush);
        // Ikon menu klik kanan: data SVG asli (verbatim dari
        // frontend/icons.js, Lucide 24) — BUKAN jejak tangan QPainter.
        // Dulu copy/clipboard digambar tangan dan busurnya pakai rect
        // yang salah (copy: rect (2,13,4,4) padahal sudut Lucide
        // butuh (2,12,4,4) + stub 1px; clipboard: dua busur kanan
        // pakai rect +2 di x) — ikonnya rusak di menu (laporan 
        // 2026-12-15, frame video t=28.9). Reload/save dulu cuma
        // aproksimasi (busur reload mulai di titik yang salah, sudut
        // save tidak membulat, tab save meleset 1px). Sekarang
        // ketujuhnya dirender dari data aslinya — kalau Lucide di
        // icons.js berubah, salin stringnya ke tabel ini. Nama tak
        // dikenal tetap mengembalikan ikon kosong (transparan).
        static const struct { const char *name; const char *svg; } kMenuIcons[] = {
            {"back", "<path d=\"M14.5 5L8 12l6.5 7\"/>"},
            {"forward", "<path d=\"M9.5 5L16 12l-6.5 7\"/>"},
            {"reload", "<path d=\"M20 12a8 8 0 1 1-2.3-5.6\"/><path d=\"M20 3v5h-5\"/>"},
            {"copy", "<rect x=\"9\" y=\"9\" width=\"13\" height=\"13\" rx=\"2\"/><path d=\"M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1\"/>"},
            {"clipboard", "<rect x=\"8\" y=\"2\" width=\"8\" height=\"4\" rx=\"1\"/><path d=\"M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2\"/>"},
            {"download", "<path d=\"M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4\"/><polyline points=\"7 10 12 15 17 10\"/><line x1=\"12\" x2=\"12\" y1=\"15\" y2=\"3\"/>"},
            {"save", "<path d=\"M15.2 3a2 2 0 0 1 1.4.6l3.8 3.8a2 2 0 0 1 .6 1.4V19a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z\"/><path d=\"M17 21v-7a1 1 0 0 0-1-1H8a1 1 0 0 0-1 1v7\"/><path d=\"M7 3v4a1 1 0 0 0 1 1h7\"/>"},
        };
        for (const auto &ic : kMenuIcons) {
            if (name == QLatin1String(ic.name)) {
                pt.drawPath(svgIconFragment(QString::fromUtf8(ic.svg)));
                break;
            }
        }
        pt.end();
        return QIcon(pm);
    }
    void showContextMenu(QWebEngineView *view, const QPoint &globalPos) {
        QJsonObject t = resolvedTheme(state_["theme"].toInt());
        int style = qBound(0, state_["theme_style"].toInt(), 5);
        bool en = state_["language"].toString("id") == "en";
        QColor ink(t["text"].toString());
        QColor muted(t["muted"].toString());
        QColor bg(t["bg"].toString());
        QColor accent(t["accent"].toString());
        // Border = teks 24% di atas bg, sama --border styles.css.
        QColor border = QColor::fromRgbF(
            ink.redF() * 0.24 + bg.redF() * 0.76,
            ink.greenF() * 0.24 + bg.greenF() * 0.76,
            ink.blueF() * 0.24 + bg.blueF() * 0.76);
        auto rgba = [](const QColor &c, double a) {
            return QString("rgba(%1,%2,%3,%4)")
                .arg(c.red()).arg(c.green()).arg(c.blue()).arg(a);
        };
        // Radius ikut gaya: Wanna Talk rigid 0, lain rounded (panel
        // 24/28 dibatasi biar menu tidak jadi kapsul).
        static const int menuR[] = {0, 16, 18, 20, 20, 12};
        static const int itemR[] = {0, 12, 14, 16, 16, 12};
        QMenu menu(view);
        menu.setAttribute(Qt::WA_TranslucentBackground);
        menu.setStyleSheet(QString(
            "QMenu{background:%1;color:%2;border:1px solid %3;"
            "border-radius:%4px;padding:6px;font-size:13px;}"
            "QMenu::item{padding:7px 18px 7px 38px;margin:1px 2px;"
            "border-radius:%5px;background:transparent;}"
            "QMenu::item:selected{background:%6;color:%2;}"
            "QMenu::item:disabled{color:%7;}"
            "QMenu::separator{height:1px;background:%3;margin:5px 12px;}"
            "QMenu::icon{left:12px;width:18px;height:18px;}")
            .arg(t["surface"].toString(), t["text"].toString(),
                 border.name())
            .arg(menuR[style]).arg(itemR[style])
            .arg(rgba(accent, 0.18), muted.name()));
        QWebEnginePage *page = view->page();
        auto add = [&](const QString &icon, const QString &label,
                       bool enabled, const std::function<void()> &fn) {
            QAction *a = menu.addAction(menuIcon(icon, ink, style), label);
            a->setEnabled(enabled);
            connect(a, &QAction::triggered, view, fn);
            return a;
        };
        add("back", en ? "Back" : "Kembali",
            view->history()->canGoBack(),
            [page] { page->triggerAction(QWebEnginePage::Back); });
        add("forward", en ? "Forward" : "Maju",
            view->history()->canGoForward(),
            [page] { page->triggerAction(QWebEnginePage::Forward); });
        add("reload", en ? "Reload" : "Muat ulang", true,
            [page] { page->triggerAction(QWebEnginePage::Reload); });
        // Salin hanya kalau ada seleksi, Tempel hanya di field teks.
        QWebEngineContextMenuRequest *req = view->lastContextMenuRequest();
        bool hasSelection = req && !req->selectedText().isEmpty();
        bool editable = req && req->isContentEditable();
        if (hasSelection || editable) {
            menu.addSeparator();
            if (hasSelection)
                add("copy", en ? "Copy" : "Salin", true,
                    [page] { page->triggerAction(QWebEnginePage::Copy); });
            if (editable) {
                const QMimeData *mime = QApplication::clipboard()->mimeData();
                add("clipboard", en ? "Paste" : "Tempel",
                    mime && mime->hasText(),
                    [page] { page->triggerAction(QWebEnginePage::Paste); });
            }
        }
        // Simpan gambar (1.0.55): klik gambar di Talk membuka popup
        // gambar polos tanpa tombol unduh, dan tombol .attach-dl di
        // Talk baru kelihatan pas hover — klik kanan gambar jadi
        // jalur unduh yang pasti, di Talk maupun di popup gambar
        // (popup juga pakai showContextMenu). "Simpan halaman" di
        // bawah menyimpan halaman, bukan berkas gambarnya.
        if (req && req->mediaType() == QWebEngineContextMenuRequest::MediaTypeImage) {
            QUrl imgUrl = req->mediaUrl();
            if (imgUrl.scheme() == "http" || imgUrl.scheme() == "https") {
                menu.addSeparator();
                add("download", en ? "Save image" : "Simpan gambar", true,
                    [this, imgUrl] {
                        writeVideoDiag("talk", "download-req menu scheme=" + imgUrl.scheme() +
                                       " host=" + imgUrl.host());
                        queueTalkDownload(imgUrl, imgUrl.fileName());
                    });
            }
        }
        menu.addSeparator();
        add("save", en ? "Save page" : "Simpan halaman", true,
            [page] { page->triggerAction(QWebEnginePage::SavePage); });
        // Panel Unduhan hanya dari view agent utama, bukan popup.
        if (views_.values().contains(view))
            add("download", en ? "Downloads" : "Unduhan", true,
                [this] { if (overlayKind_ != "downloads")
                             toggleOverlay("downloads"); });
        menu.exec(globalPos);
    }
    void toggleOverlay(const QString &kind) {
        if (overlayKind_ == kind) { closeOverlay(); return; }
        hidePopout();
        ensureOverlay();
        overlayKind_ = kind;
        layoutShell();
        overlayView_->show();
        overlayView_->raise();
        overlayView_->update();
        emitTo(overlayView_, "overlay-kind", kind);
        pushState();
    }
    void closeOverlay() {
        overlayKind_.clear();
        if (overlayView_) overlayView_->hide();
        pushState();
    }
    void showPopout(const Account &a, const QString &text, const QJsonValue &download) {
        if (!overlayKind_.isEmpty()) return; // jangan tumpuk panel terbuka
        QJsonObject payload{{"accountId", a.id}, {"name", a.name}, {"text", text},
                            {"service", a.service}};
        QJsonObject avatars = state_["account_avatars"].toObject();
        QJsonObject autoAvatars = state_["account_auto_avatars"].toObject();
        if (avatars.contains(a.id)) payload["avatar"] = avatars[a.id];
        else if (autoAvatarAllowed(a) && autoAvatars.contains(a.id))
            payload["avatar"] = autoAvatars[a.id].toObject()["data_url"];
        if (!download.isNull()) payload["download"] = download;
        pendingPopout_ = payload;
        ensurePopout();
        layoutShell();
        popoutView_->show();
        popoutView_->raise();
        popoutView_->update();
        emitTo(popoutView_, "popout", payload);
        popoutTimer_->start(download.isNull() ? 4000 : (download.toObject()["state"].toString()=="progress" ? 20000 : 8000));
    }

    // ----- zoom agent + toolbar PDF / pill persen -----
    // Ctrl+scroll zoom ke arah kursor, pinch (gesture + native
    // touchpad; pinch touchpad Windows sering datang sebagai
    // Ctrl+wheel sintetis, jalur itu ikut tertangani), Ctrl +/-/0.
    // Zoom persisten per agent di state.json "zoom" map id->faktor
    // double (format Tauri, 1.0 = 100%), clamp 0.25-5.
    // Toolbar melayang bawah-tengah: penuh (- persen + fit) hanya
    // saat halaman PDF terdeteksi; di halaman web biasa pill persen
    // saja muncul tiap zoom berubah lalu fade sesudah 2,6 detik.
    // Klik persen = reset 100% di dua mode.
    // Pan: Ctrl+drag (atau drag tombol tengah) saat PDF zoom >100%.
    // Drag biasa SENGAJA tidak dipakai supaya seleksi teks PDF/web
    // tidak rusak; pan dikirim sebagai wheel sintetis ke child
    // native supaya viewer PDF internal (JS-nya tidak bisa diakses)
    // ikut bergeser, bukan cuma window.scrollBy.
    // "Fit" = reset 100%: skala fit-to-width viewer PDF tidak
    // diekspos Qt WebEngine, jadi 100% patokan jujurnya.
    static double clampZoom(double f) { return qBound(0.25, f, 5.0); }
    double savedZoom(const QString &id) {
        QJsonValue v = state_["zoom"].toObject().value(id);
        return v.isDouble() ? clampZoom(v.toDouble()) : 1.0;
    }
    QString agentIdForObject(QObject *o) {
        for (QObject *cur = o; cur; cur = cur->parent())
            for (auto it = views_.cbegin(); it != views_.cend(); ++it)
                if (it.value() == cur) return it.key();
        return {};
    }
    void installZoomFilters(QWidget *root, bool grabRoot = true) {
        if (!root) return;
        QList<QWidget *> targets{root};
        targets += root->findChildren<QWidget *>();
        for (QWidget *w : targets)
            w->installEventFilter(this);
        // Pinch gesture HANYA di view, jangan di child native
        // WebEngine: grabGesture di child bikin recognizer Qt
        // ikut memegang urutan sentuh dan scroll sentuh/touchpad
        // bisa terkunci (laporan 2026-12-11 19:37 WIB
        // tidak bisa scrolling). Pinch touchpad Windows tetap
        // tertangani lewat Ctrl+wheel sintetis + NativeGesture.
        if (grabRoot) root->grabGesture(Qt::PinchGesture);
    }
    static bool isPdfUrl(const QUrl &url) {
        return url.path().toLower().endsWith(".pdf") ||
               url.query().toLower().contains(".pdf");
    }
    void setPdfAgent(const QString &id, bool pdf) {
        bool was = pdfAgents_.contains(id);
        if (pdf) pdfAgents_.insert(id); else pdfAgents_.remove(id);
        // Selalu paksa zoomFactor, bukan cuma saat status berubah:
        // zoom tersimpan bisa kepasang lagi sesudah deteksi pertama.
        if (pdf) {
            if (QWebEngineView *v = views_.value(id))
                if (v->zoomFactor() != 1.0) v->setZoomFactor(1.0);
        }
        if (was != pdf) {
            // setZoomFactor meng-scale SELURUH halaman termasuk UI
            // viewer PDF (laporan 2026-12-09: Ctrl+scroll di
            // PDF malah ngezoom semuanya, PDF tidak bisa scroll).
            // Di PDF zoomFactor wajib 100%, zoom dokumen dipegang
            // viewer internal; zoom web tersimpan tidak ditimpa.
            if (QWebEngineView *v = views_.value(id))
                v->setZoomFactor(pdf ? 1.0 : savedZoom(id));
            if (id == activeId_) layoutPdfToolbar();
        }
    }
    void updatePdfDetection(const QString &id, const QUrl &url) {
        // URL .pdf langsung pasti PDF. URL bukan .pdf JANGAN langsung
        // dicabut: PDF bisa disajikan tanpa .pdf di URL (blob/drive),
        // pencabutan diputus probe contentType sesudah load. Cabut
        // buru-buru bikin zoom web balik nge-scale viewer sesaat.
        if (isPdfUrl(url)) setPdfAgent(id, true);
    }
    void probePdfContentType(const QString &id) {
        QWebEngineView *v = views_.value(id);
        if (!v || isPdfUrl(v->url())) return; // URL .pdf sudah cukup
        QUrl at = v->url();
        v->page()->runJavaScript(
            "(function(){"
            "if(document.contentType==='application/pdf'||"
            "document.querySelector('embed,object'))"
            "return 'application/pdf';"
            "function hasCanvas(d){try{return !!d.querySelector('canvas')}"
            "catch(e){return false}}"
            "var c=hasCanvas(document);"
            "if(!c){var f=document.querySelectorAll('iframe');"
            "for(var i=0;i<f.length;i++){"
            "try{if(f[i].contentDocument&&hasCanvas(f[i].contentDocument))"
            "{c=true;break}}catch(e){}}}"
            "return c?'canvas':''})()",
            [this, id, v, at](const QVariant &r) {
                if (views_.value(id) != v || v->url() != at) return;
                if (at.host().contains("muse.ai")) {
                    canvasZoomAgents_.insert(id);
                    setPdfAgent(id, false);
                } else if (r.isValid()) {
                    canvasZoomAgents_.remove(id);
                    if (r.toString() == "application/pdf") {
                    setPdfAgent(id, true);
                    } else {
                        // JS jalan dan halaman bukan PDF/embed: cabut.
                        setPdfAgent(id, false);
                    }
                } else if (!at.isEmpty() && at.scheme() != "about") {
                    // JS gagal total = halaman viewer PDF internal
                    // (script ditolak) yang URL-nya tidak berakhiran
                    // .pdf (blob/Drive/redirect). Dulu status tidak
                    // pernah nyala di jalur ini, Ctrl+scroll tetap
                    // nge-scale semuanya (laporan 2026-12-09
                    // 16:20, sesudah 1.0.16). Halaman web biasa JS-nya
                    // selalu jalan, jadi invalid di sini = PDF.
                    setPdfAgent(id, true);
                }
            });
    }
    QIcon zoomIcon(int kind, const QColor &color) {
        QPixmap pm(40, 40);
        pm.fill(Qt::transparent);
        QPainter pt(&pm);
        pt.setRenderHint(QPainter::Antialiasing);
        pt.setPen(QPen(color, 3.4, Qt::SolidLine, Qt::RoundCap, Qt::RoundJoin));
        if (kind == 0) {          // minus (ikon universal, tanpa label)
            pt.drawLine(10, 20, 30, 20);
        } else if (kind == 1) {   // plus
            pt.drawLine(20, 10, 20, 30);
            pt.drawLine(10, 20, 30, 20);
        } else {                  // fit/reset: empat sudut maximize
            pt.drawPolyline(QPolygon{{9, 17}, {9, 9}, {17, 9}});
            pt.drawPolyline(QPolygon{{23, 9}, {31, 9}, {31, 17}});
            pt.drawPolyline(QPolygon{{31, 23}, {31, 31}, {23, 31}});
            pt.drawPolyline(QPolygon{{17, 31}, {9, 31}, {9, 23}});
        }
        pt.end();
        return QIcon(pm);
    }
    void makePdfToolbar() {
        pdfToolbar_ = new QWidget(this);
        pdfToolbar_->setObjectName("pdfToolbar");
        pdfToolbar_->setAttribute(Qt::WA_StyledBackground);
        auto *lay = new QHBoxLayout(pdfToolbar_);
        lay->setContentsMargins(4, 4, 4, 4);
        lay->setSpacing(2);
        auto makeBtn = [this, lay](int minW) {
            auto *b = new QPushButton(pdfToolbar_);
            b->setFixedSize(minW, 36);
            b->setIconSize(QSize(20, 20));
            b->setFocusPolicy(Qt::NoFocus); // jangan curi keyboard dari halaman
            b->setCursor(Qt::PointingHandCursor);
            lay->addWidget(b);
            return b;
        };
        zoomOutBtn_ = makeBtn(36);
        zoomPercentBtn_ = makeBtn(58);
        zoomInBtn_ = makeBtn(36);
        zoomFitBtn_ = makeBtn(36);
        connect(zoomOutBtn_, &QPushButton::clicked, this,
                [this] { zoomStep(activeId_, -1); });
        connect(zoomInBtn_, &QPushButton::clicked, this,
                [this] { zoomStep(activeId_, 1); });
        connect(zoomFitBtn_, &QPushButton::clicked, this,
                [this] { resetZoom(activeId_); });
        connect(zoomPercentBtn_, &QPushButton::clicked, this,
                [this] { resetZoom(activeId_); });
        toolbarOpacity_ = new QGraphicsOpacityEffect(pdfToolbar_);
        toolbarOpacity_->setOpacity(1.0);
        pdfToolbar_->setGraphicsEffect(toolbarOpacity_);
        toolbarFade_ = new QPropertyAnimation(toolbarOpacity_, "opacity", this);
        toolbarFade_->setDuration(280);
        connect(toolbarFade_, &QPropertyAnimation::finished, this, [this] {
            if (!pdfAgents_.contains(activeId_)) pdfToolbar_->hide();
        });
        zoomPillTimer_ = new QTimer(this);
        zoomPillTimer_->setSingleShot(true);
        connect(zoomPillTimer_, &QTimer::timeout, this, [this] {
            if (pdfAgents_.contains(activeId_)) return; // PDF: tetap tampil
            toolbarFade_->stop();
            toolbarFade_->setStartValue(toolbarOpacity_->opacity());
            toolbarFade_->setEndValue(0.0);
            toolbarFade_->start();
        });
        zoomSaveTimer_ = new QTimer(this);
        zoomSaveTimer_->setSingleShot(true);
        connect(zoomSaveTimer_, &QTimer::timeout, this, [this] { saveState(); });
        pdfToolbar_->hide();
    }
    void refreshPdfToolbar() {
        if (!pdfToolbar_) return;
        bool pdf = pdfAgents_.contains(activeId_);
        QWebEngineView *v = views_.value(activeId_);
        int pct = qRound((v ? v->zoomFactor() : savedZoom(activeId_)) * 100);
        zoomPercentBtn_->setText(QString("%1%").arg(pct));
        zoomPercentBtn_->setAccessibleName(
            state_["language"].toString("id") == "en"
                ? QString("Zoom %1%, click to reset 100%").arg(pct)
                : QString("Zoom %1%, klik untuk reset 100%").arg(pct));
        zoomOutBtn_->setVisible(pdf);
        zoomInBtn_->setVisible(pdf);
        zoomFitBtn_->setVisible(pdf);
        QJsonObject t = resolvedTheme(state_["theme"].toInt());
        int style = qBound(0, state_["theme_style"].toInt(), 5);
        bool en = state_["language"].toString("id") == "en";
        QString sig = t["surface"].toString() + t["text"].toString() +
                      t["muted"].toString() + t["accent"].toString() +
                      QString::number(style) + (en ? "en" : "id");
        if (sig == toolbarStyleSig_) return;
        toolbarStyleSig_ = sig;
        // Radius ikut gaya: Wanna Talk rigid 0, gaya lain pill (panel
        // radius 24/28 dibatasi setengah tinggi toolbar 44).
        static const int barR[] = {0, 22, 22, 22, 22, 12};
        static const int btnR[] = {0, 14, 16, 18, 18, 12};
        QColor accent(t["accent"].toString());
        QString hover = QString("rgba(%1,%2,%3,0.18)")
                            .arg(accent.red()).arg(accent.green()).arg(accent.blue());
        QString press = QString("rgba(%1,%2,%3,0.32)")
                            .arg(accent.red()).arg(accent.green()).arg(accent.blue());
        pdfToolbar_->setStyleSheet(QString(
            "QWidget#pdfToolbar{background:%1;border:1px solid %2;border-radius:%3px;}"
            "QPushButton{background:transparent;border:none;border-radius:%4px;"
            "color:%5;font-size:14px;font-weight:600;padding:0 6px;}"
            "QPushButton:hover{background:%6;}"
            "QPushButton:pressed{background:%7;}")
            .arg(t["surface"].toString(), t["muted"].toString())
            .arg(barR[style]).arg(btnR[style])
            .arg(t["text"].toString(), hover, press));
        QColor ink(t["text"].toString());
        zoomOutBtn_->setIcon(zoomIcon(0, ink));
        zoomInBtn_->setIcon(zoomIcon(1, ink));
        zoomFitBtn_->setIcon(zoomIcon(2, ink));
        // Ikon universal tanpa label terlihat; tooltip + aria saja.
        zoomOutBtn_->setToolTip(en ? "Zoom out (Ctrl+-)" : "Perkecil (Ctrl+-)");
        zoomOutBtn_->setAccessibleName(zoomOutBtn_->toolTip());
        zoomInBtn_->setToolTip(en ? "Zoom in (Ctrl++)" : "Perbesar (Ctrl++)");
        zoomInBtn_->setAccessibleName(zoomInBtn_->toolTip());
        zoomFitBtn_->setToolTip(en ? "Fit / reset 100% (Ctrl+0)"
                                   : "Pas / reset 100% (Ctrl+0)");
        zoomFitBtn_->setAccessibleName(zoomFitBtn_->toolTip());
        zoomPercentBtn_->setToolTip(en ? "Reset zoom 100% (Ctrl+0)"
                                       : "Reset zoom 100% (Ctrl+0)");
        zoomPercentBtn_->setAccessibleName(zoomPercentBtn_->toolTip());
    }
    void layoutPdfToolbar() {
        if (!pdfToolbar_) return;
        refreshPdfToolbar();
        bool pdf = pdfAgents_.contains(activeId_);
        if (pdf) { pdfToolbar_->hide(); return; }
        bool pill = zoomPillTimer_ && zoomPillTimer_->isActive();
        bool fading = toolbarFade_ &&
                      toolbarFade_->state() == QAbstractAnimation::Running;
        if (!pdf && !pill && !fading) { pdfToolbar_->hide(); return; }
        pdfToolbar_->adjustSize();
        QSize sz = pdfToolbar_->sizeHint();
        int x = qBound(8, (width() - sz.width()) / 2, qMax(8, width() - sz.width() - 8));
        int y = qMax(8, height() - sz.height() - 18);
        pdfToolbar_->setGeometry(x, y, sz.width(), sz.height());
        pdfToolbar_->show();
        pdfToolbar_->raise();
    }
    void showZoomIndicator() {
        if (!pdfToolbar_) return;
        toolbarFade_->stop();
        toolbarOpacity_->setOpacity(1.0);
        if (pdfAgents_.contains(activeId_)) zoomPillTimer_->stop();
        else zoomPillTimer_->start(2600); // web: fade sesudah 2,6 detik
        layoutPdfToolbar();
        // Overlay/popout tetap di atas toolbar.
        if (overlayView_ && overlayView_->isVisible()) overlayView_->raise();
        if (popoutView_ && popoutView_->isVisible()) popoutView_->raise();
    }
    void setZoomFor(const QString &id, double factor, const QPoint &anchor) {
        QWebEngineView *v = views_.value(id);
        if (!v) return;
        double old = v->zoomFactor();
        double next = clampZoom(factor);
        if (qAbs(next - old) < 0.0001) {
            if (id == activeId_) showZoomIndicator();
            return;
        }
        v->setZoomFactor(next);
        QJsonObject zoom = state_["zoom"].toObject();
        zoom[id] = next;
        state_["zoom"] = zoom;
        if (zoomSaveTimer_) zoomSaveTimer_->start(400); // debounce wheel/pinch
        // Jangkar kursor/tengah: geser scroll sebesar selisih posisi
        // titik jangkar dalam CSS px sebelum/sesudah zoom. Best
        // effort: halaman web biasa kena; viewer PDF internal bisa
        // menolak JS, di sana zoom tetap jalan dan viewer menata
        // halamannya sendiri.
        if (anchor.x() >= 0 && anchor.y() >= 0) {
            double dx = anchor.x() * (1.0 / old - 1.0 / next);
            double dy = anchor.y() * (1.0 / old - 1.0 / next);
            if (qAbs(dx) > 0.5 || qAbs(dy) > 0.5)
                v->page()->runJavaScript(QString("window.scrollBy(%1,%2)")
                    .arg(dx, 0, 'f', 2).arg(dy, 0, 'f', 2));
        }
        if (id == activeId_) showZoomIndicator();
    }
    bool zoomKeyGuard() {
        // QShortcut + fallback KeyPress bisa sama-sama terpanggil
        // untuk satu tekanan; yang kedua dalam 70ms diabaikan.
        qint64 now = QDateTime::currentMSecsSinceEpoch();
        if (now - lastZoomKeyMs_ < 70) return false;
        lastZoomKeyMs_ = now;
        return true;
    }
    // Teruskan zoom ke viewer PDF internal sebagai Ctrl+wheel /
    // Ctrl+0 sintetis di tengah view: dokumen yang zoom, bukan
    // seluruh halaman.
    void forwardPdfZoom(QWebEngineView *v, int dir) {
        QWidget *target = v->focusProxy() ? v->focusProxy() : v;
        QPoint pos = target->rect().center();
        if (dir == 0) {
            QKeyEvent press(QEvent::KeyPress, Qt::Key_0,
                            Qt::ControlModifier, "0");
            QKeyEvent release(QEvent::KeyRelease, Qt::Key_0,
                              Qt::ControlModifier, "0");
            QApplication::sendEvent(target, &press);
            QApplication::sendEvent(target, &release);
            return;
        }
        QWheelEvent we(pos, target->mapToGlobal(pos), QPoint(),
                       QPoint(0, dir > 0 ? 120 : -120),
                       Qt::NoButton, Qt::ControlModifier,
                       Qt::NoScrollPhase, false);
        QApplication::sendEvent(target, &we);
    }
    void zoomStep(const QString &id, int dir) {
        QWebEngineView *v = views_.value(id);
        if (!v || !zoomKeyGuard()) return;
        if (pdfAgents_.contains(id)) { forwardPdfZoom(v, dir); return; }
        setZoomFor(id, v->zoomFactor() * (dir > 0 ? 1.2 : 1.0 / 1.2),
                   v->rect().center());
    }
    void resetZoom(const QString &id) {
        QWebEngineView *v = views_.value(id);
        if (!v || !zoomKeyGuard()) return;
        if (pdfAgents_.contains(id)) { forwardPdfZoom(v, 0); return; }
        setZoomFor(id, 1.0, v->rect().center());
    }
    bool handleZoomEvent(QObject *o, QEvent *e) {
        switch (e->type()) {
        case QEvent::ChildAdded: case QEvent::Enter: case QEvent::Leave:
        case QEvent::Wheel: case QEvent::NativeGesture: case QEvent::Gesture:
        case QEvent::KeyPress: case QEvent::MouseButtonPress:
        case QEvent::MouseMove: case QEvent::MouseButtonRelease:
            break;
        default:
            return false;
        }
        // Wheel TANPA Ctrl = scroll biasa, WAJIB lolos utuh di
        // semua permukaan (chat, Space, PDF, galeri, panel).
        // Keluar paling awal, sebelum guard dedupe di bawah:
        // guard itu mengembalikan true untuk event yang pointer+
        // timestamp-nya sama dengan event zoom terakhir, dan
        // wheel polos yang kebetulan memakai ulang alamat event
        // yang sama ikut tertelan (scroll mati sesudah zoom,
        // laporan 2026-12-11 19:37 WIB). Wheel polos juga
        // membatalkan pan yang nyangkut (release hilang di luar
        // jendela) supaya MouseMove tidak terus melawan scroll.
        if (e->type() == QEvent::Wheel &&
            !(static_cast<QWheelEvent *>(e)->modifiers() &
              Qt::ControlModifier)) {
            if (panning_) {
                panning_ = false;
                panTarget_ = nullptr;
                QApplication::restoreOverrideCursor();
            }
            return false;
        }
        // Child native WebEngine lahir belakangan: pasang filter +
        // pinch ke child baru (pola ChildAdded fix sudut panel).
        if (e->type() == QEvent::ChildAdded) {
            if (!agentIdForObject(o).isEmpty()) {
                auto *child = static_cast<QChildEvent *>(e)->child();
                if (auto *w = qobject_cast<QWidget *>(child))
                    installZoomFilters(w, false); // filter saja, tanpa grab
            }
            return false;
        }
        if (o == pdfToolbar_) {
            if (e->type() == QEvent::Enter) {
                zoomPillTimer_->stop();
                toolbarFade_->stop();
                toolbarOpacity_->setOpacity(1.0);
            } else if (e->type() == QEvent::Leave &&
                       !pdfAgents_.contains(activeId_) &&
                       !pdfToolbar_->geometry().contains(
                           mapFromGlobal(QCursor::pos()))) {
                zoomPillTimer_->start(1200);
            }
            return false;
        }
        QString id = agentIdForObject(o);
        if (id.isEmpty()) return false;
        QWebEngineView *view = views_.value(id);
        auto *widget = qobject_cast<QWidget *>(o);
        if (!view || !widget) return false;
        // Filter terpasang di qApp + view + child: satu event bisa
        // lewat sini lebih dari sekali, jangan zoom dobel.
        quint64 ts = 0;
        if (auto *ie = dynamic_cast<QInputEvent *>(e)) ts = ie->timestamp();
        qint64 nowMs = QDateTime::currentMSecsSinceEpoch();
        if (e == lastZoomEvent_ && ts == lastZoomEventTs_ &&
            nowMs - lastZoomEventMs_ < 5)
            return true;
        auto mark = [&] {
            lastZoomEvent_ = e; lastZoomEventTs_ = ts; lastZoomEventMs_ = nowMs;
        };
        switch (e->type()) {
        case QEvent::Wheel: {
            auto *we = static_cast<QWheelEvent *>(e);
            if (!(we->modifiers() & Qt::ControlModifier)) return false;
            if (pdfAgents_.contains(id) ||
                (canvasZoomAgents_.contains(id) &&
                 zoomPassAgents_.contains(id)))
                return false; // viewer PDF / canvas Space / panel PDF
            mark();
            double factor = view->zoomFactor();
            if (we->angleDelta().y() != 0)
                factor *= qPow(1.2, we->angleDelta().y() / 120.0);
            else if (we->pixelDelta().y() != 0)
                factor *= qExp(we->pixelDelta().y() * 0.005);
            else
                return true;
            setZoomFor(id, factor, widget->mapTo(view, we->position().toPoint()));
            return true;
        }
        case QEvent::NativeGesture: {
            auto *ng = static_cast<QNativeGestureEvent *>(e);
            if (ng->gestureType() != Qt::ZoomNativeGesture) return false;
            if (pdfAgents_.contains(id) ||
                (canvasZoomAgents_.contains(id) &&
                 zoomPassAgents_.contains(id)))
                return false; // viewer PDF / canvas Space / panel PDF
            mark();
            setZoomFor(id, view->zoomFactor() * (1.0 + ng->value()),
                       widget->mapTo(view, ng->position().toPoint()));
            return true;
        }
        case QEvent::Gesture: {
            auto *ge = static_cast<QGestureEvent *>(e);
            auto *pinch = static_cast<QPinchGesture *>(
                ge->gesture(Qt::PinchGesture));
            if (!pinch || pdfAgents_.contains(id) ||
                (canvasZoomAgents_.contains(id) &&
                 zoomPassAgents_.contains(id))) return false;
            mark();
            if (pinch->state() == Qt::GestureStarted) lastPinchScale_ = 1.0;
            double scale = pinch->scaleFactor();
            if (lastPinchScale_ > 0 && scale > 0 &&
                pinch->state() != Qt::GestureStarted) {
                QPoint center = widget->mapTo(
                    view, pinch->centerPoint().toPoint());
                setZoomFor(id, view->zoomFactor() * scale / lastPinchScale_,
                           center);
            }
            lastPinchScale_ = scale;
            return true;
        }
        case QEvent::KeyPress: {
            auto *ke = static_cast<QKeyEvent *>(e);
            if (!(ke->modifiers() & Qt::ControlModifier) ||
                (ke->modifiers() & Qt::AltModifier) ||
                pdfAgents_.contains(id))
                return false; // PDF: shortcut zoom milik viewer
            if (ke->key() == Qt::Key_Plus || ke->key() == Qt::Key_Equal) {
                mark(); zoomStep(id, 1); return true;
            }
            if (ke->key() == Qt::Key_Minus) { mark(); zoomStep(id, -1); return true; }
            if (ke->key() == Qt::Key_0) { mark(); resetZoom(id); return true; }
            return false;
        }
        case QEvent::MouseButtonPress: {
            auto *me = static_cast<QMouseEvent *>(e);
            bool panButton = me->button() == Qt::MiddleButton ||
                (me->button() == Qt::LeftButton &&
                 (me->modifiers() & Qt::ControlModifier));
            // Pan drag di PDF dipegang viewer internal; intercept
            // kita bikin scroll dokumen mati.
            if (!panButton || pdfAgents_.contains(id) ||
                view->zoomFactor() <= 1.001)
                return false;
            mark();
            panning_ = true;
            panLast_ = me->globalPosition().toPoint();
            panTarget_ = widget;
            QApplication::setOverrideCursor(Qt::ClosedHandCursor);
            return true;
        }
        case QEvent::MouseMove: {
            if (!panning_ || !panTarget_) return false;
            auto *me = static_cast<QMouseEvent *>(e);
            // Release bisa hilang (lepas di luar jendela / Alt+Tab):
            // tanpa tombol tertahan pan wajib batal, kalau tidak
            // semua MouseMove tertelan dan wheel sintetis pan
            // melawan scroll pengguna terus-menerus.
            if (!(me->buttons() &
                  (Qt::LeftButton | Qt::MiddleButton))) {
                panning_ = false;
                panTarget_ = nullptr;
                QApplication::restoreOverrideCursor();
                return false;
            }
            mark();
            QPoint now = me->globalPosition().toPoint();
            QPoint delta = now - panLast_;
            panLast_ = now;
            if (!delta.isNull()) {
                QPoint pos = panTarget_->mapFromGlobal(now);
                QWheelEvent we(pos, now, delta, QPoint(0, 0),
                               Qt::NoButton, Qt::NoModifier,
                               Qt::ScrollUpdate, false);
                QApplication::sendEvent(panTarget_, &we);
            }
            return true;
        }
        case QEvent::MouseButtonRelease: {
            if (!panning_) return false;
            mark();
            panning_ = false;
            panTarget_ = nullptr;
            QApplication::restoreOverrideCursor();
            return true;
        }
        default:
            return false;
        }
    }

    // Pemutar video native di dalam app: QMediaPlayer di Windows
    // memakai Media Foundation, H.264/AAC jalan tanpa codec
    // proprietary di WebEngine. Jendela sendiri, kontrol ikon
    // universal play/pause + slider + X tutup.
    void openNativePlayer(const QString &path) {
        auto *win = new QMainWindow();
        win->setAttribute(Qt::WA_DeleteOnClose);
        win->setWindowTitle("Video — Wanna");
        win->resize(720, 520);
        auto *central = new QWidget(win);
        auto *lay = new QVBoxLayout(central);
        lay->setContentsMargins(0, 0, 0, 0);
        lay->setSpacing(0);
        auto *video = new QVideoWidget(central);
        video->setStyleSheet("background:#000");
        lay->addWidget(video, 1);
        auto *bar = new QWidget(central);
        auto *barLay = new QHBoxLayout(bar);
        barLay->setContentsMargins(10, 6, 10, 6);
        auto *playBtn = new QPushButton(bar);
        playBtn->setToolTip("Jeda");
        playBtn->setAccessibleName("Jeda");
        auto *seek = new QSlider(Qt::Horizontal, bar);
        auto *closeBtn = new QPushButton(bar);
        closeBtn->setToolTip("Tutup");
        closeBtn->setAccessibleName("Tutup");
        barLay->addWidget(playBtn);
        barLay->addWidget(seek, 1);
        barLay->addWidget(closeBtn);
        lay->addWidget(bar);
        win->setCentralWidget(central);
        auto *player = new QMediaPlayer(win);
        auto *audio = new QAudioOutput(win);
        player->setAudioOutput(audio);
        player->setVideoOutput(video);
        auto setPlayIcon = [playBtn](bool playing) {
            QPixmap pm(28, 28); pm.fill(Qt::transparent);
            QPainter pt(&pm);
            pt.setRenderHint(QPainter::Antialiasing);
            pt.setBrush(QColor(230, 230, 230));
            pt.setPen(Qt::NoPen);
            if (playing) {
                pt.drawRect(7, 6, 5, 16);
                pt.drawRect(16, 6, 5, 16);
            } else {
                pt.drawPolygon(QPolygon{{9, 6}, {9, 22}, {22, 14}});
            }
            playBtn->setIcon(QIcon(pm));
            playBtn->setToolTip(playing ? "Jeda" : "Putar");
            playBtn->setAccessibleName(playing ? "Jeda" : "Putar");
        };
        setPlayIcon(true);
        {
            QPixmap pm(28, 28); pm.fill(Qt::transparent);
            QPainter pt(&pm);
            pt.setRenderHint(QPainter::Antialiasing);
            pt.setPen(QPen(QColor(230, 230, 230), 2.6,
                           Qt::SolidLine, Qt::RoundCap));
            pt.drawLine(8, 8, 20, 20);
            pt.drawLine(20, 8, 8, 20);
            closeBtn->setIcon(QIcon(pm));
        }
        connect(playBtn, &QPushButton::clicked, player, [player] {
            if (player->playbackState() == QMediaPlayer::PlayingState)
                player->pause();
            else
                player->play();
        });
        connect(player, &QMediaPlayer::playbackStateChanged, win,
                [setPlayIcon](QMediaPlayer::PlaybackState st) {
                    setPlayIcon(st == QMediaPlayer::PlayingState);
                });
        connect(player, &QMediaPlayer::durationChanged, seek,
                [seek](qint64 d) { seek->setRange(0, int(d)); });
        connect(player, &QMediaPlayer::positionChanged, seek,
                [seek](qint64 pos) {
                    if (!seek->isSliderDown()) seek->setValue(int(pos));
                });
        connect(seek, &QSlider::sliderReleased, player,
                [player, seek] { player->setPosition(seek->value()); });
        connect(closeBtn, &QPushButton::clicked, win, &QWidget::close);
        player->setSource(QUrl::fromLocalFile(path));
        win->show();
        player->play();
    }

    // ----- unduhan -----
    // Riwayat disimpan di state.json (field "downloads", maks 50
    // terbaru) supaya panel Unduhan tidak kosong sesudah restart.
    void persistDownloads() {
        QList<QPair<qint64, QString>> order;
        for (auto it = downloads_.begin(); it != downloads_.end(); ++it)
            order.append({it->started, it.key()});
        std::sort(order.begin(), order.end());
        while (order.size() > 50) {
            auto oldest = order.takeFirst();
            if (downloads_[oldest.second].state != "progress")
                downloads_.remove(oldest.second);
        }
        QJsonArray arr;
        for (auto &kv : order) {
            if (!downloads_.contains(kv.second)) continue;
            const auto &r = downloads_[kv.second];
            arr.append(QJsonObject{{"id", kv.second},
                                   {"accountId", r.accountId},
                                   {"filename", r.filename},
                                   {"path", r.path},
                                   {"state", r.state},
                                   {"received", double(r.received)},
                                   {"total", double(r.total)},
                                   {"started", double(r.started)}});
        }
        state_["downloads"] = arr;
        saveState();
    }
    QJsonArray downloadsJson() {
        QList<QPair<qint64, QString>> order;
        for (auto it = downloads_.begin(); it != downloads_.end(); ++it)
            order.append({it->started, it.key()});
        std::sort(order.begin(), order.end(),
                  [](const auto &a, const auto &b) { return a > b; });
        QJsonArray arr;
        for (auto &kv : order) {
            const auto &r = downloads_[kv.second];
            arr.append(QJsonObject{{"id", kv.second},
                                   {"filename", r.filename},
                                   {"state", r.state},
                                   {"received", double(r.received)},
                                   {"total", double(r.total)},
                                   {"exists", QFileInfo::exists(r.path)}});
        }
        return arr;
    }
    QString downloadDir() {
        QString custom = state_["download_dir"].toString().trimmed();
        if (!custom.isEmpty() && QFileInfo(custom).isDir()) return custom;
        return QStandardPaths::writableLocation(
            QStandardPaths::DownloadLocation);
    }
    void onDownload(const QString &accountId, QWebEngineDownloadRequest *dl) {
        // Unduhan video buat pemutar native: video yang mau diputar
        // simpan ke temp, selesai langsung putar di app, tidak masuk
        // folder Downloads.
        // Putar HANYA kalau video diminta lewat tombol play
        // (WANNA_PLAY_VIDEO / fallback niat-tidak-ketemu); unduhan
        // mp4 biasa dan media yang ke-load sendiri (mis. video
        // avatar profil) tidak membuka jendela video (2026-12-13).
        bool fromPlayButton =
            pendingVideoUrls_.remove(dl->url().toString());
        // Hanya video yang mau diputar yang masuk temp; mp4 biasa
        // yang diunduh sebagai file jatuh ke jalur unduhan normal
        // di bawah (folder Downloads), bukan hilang di temp.
        if (fromPlayButton) {
            QString dir = QStandardPaths::writableLocation(
                QStandardPaths::TempLocation) + "/wanna-video";
            QDir().mkpath(dir);
            dl->setDownloadDirectory(dir);
            QString fileName = dl->downloadFileName();
            if (!fileName.contains('.')) fileName += ".mp4";
            dl->setDownloadFileName(
                QString("video-%1-%2").arg(++downloadSeq_).arg(fileName));
            QString path = dir + "/" + dl->downloadFileName();
            connect(dl, &QWebEngineDownloadRequest::stateChanged,
                    this, [this, dl, path, fromPlayButton] {
                if (dl->state() ==
                    QWebEngineDownloadRequest::DownloadCompleted) {
                    QFileInfo fi(path);
                    QString suf = fi.suffix().toLower();
                    if (fromPlayButton && fi.size() > 100000 &&
                        (suf == "mp4" || suf == "mov" ||
                         suf == "m4v" || suf == "webm"))
                        openNativePlayer(path);
                }
            });
            dl->accept();
            return;
        }
        QString dir = downloadDir();
        QDir().mkpath(dir);
        dl->setDownloadDirectory(dir);
        QString name = dl->downloadFileName();
        QString target = dir + "/" + name;
        for (int i = 1; QFileInfo::exists(target); i++) {
            QFileInfo fi(name);
            target = QString("%1/%2 (%3).%4").arg(dir, fi.completeBaseName()).arg(i).arg(fi.suffix());
        }
        dl->setDownloadFileName(QFileInfo(target).fileName());
        QString id = QString("dl%1").arg(++downloadSeq_);
        downloads_[id] = {accountId, QFileInfo(target).fileName(), target,
                          "progress", 0, 0,
                          QDateTime::currentMSecsSinceEpoch()};
        persistDownloads();
        pushState();
        Account a = findAccount(accountId);
        auto progress = [this, id, a, dl] {
            downloads_[id].received = dl->receivedBytes();
            downloads_[id].total = dl->totalBytes();
            // Panel Unduhan terbuka: segarkan progresnya (maks 2x/detik),
            // walau pop-out-nya sudah ditutup pengguna.
            qint64 nowPush = QDateTime::currentMSecsSinceEpoch();
            if (overlayKind_ == "downloads" &&
                nowPush - lastDownloadPush_ >= 500) {
                lastDownloadPush_ = nowPush;
                pushState();
            }
            if (dismissedDownloads_.contains(id)) return;
            qint64 nowMs = QDateTime::currentMSecsSinceEpoch();
            bool fin = downloads_[id].state != "progress";
            if (!fin && nowMs - lastDownloadPopout_ < 1000) return;
            lastDownloadPopout_ = nowMs;
            QJsonObject d{{"id", id}, {"filename", downloads_[id].filename},
                          {"state", downloads_[id].state},
                          {"received", double(dl->receivedBytes())},
                          {"total", double(dl->totalBytes())}};
            showPopout(a, downloads_[id].state == "done" ? "Unduhan selesai" : "Mengunduh…", d);
        };
        connect(dl, &QWebEngineDownloadRequest::receivedBytesChanged, this, progress);
        connect(dl, &QWebEngineDownloadRequest::stateChanged, this, [this, id, progress, dl] {
            if (dl->state() == QWebEngineDownloadRequest::DownloadCompleted)
                downloads_[id].state = "done";
            else if (dl->state() == QWebEngineDownloadRequest::DownloadInterrupted ||
                     dl->state() == QWebEngineDownloadRequest::DownloadCancelled)
                downloads_[id].state = "failed";
            if (downloads_[id].state != "progress") {
                downloads_[id].received = dl->receivedBytes();
                downloads_[id].total = dl->totalBytes();
                persistDownloads();
                pushState();
            }
            progress();
        });
        dl->accept();
        progress();
    }

    // Luminansi latar halaman aktif buat tint tombol W melayang:
    // terang -> W hitam, gelap -> W putih. Dulu pageBgLum selalu
    // null di Qt, W putih terus dan nyaris hilang di halaman/tema
    // terang (2026-12-08 23:17 WIB).
    void probePageBgLum() {
        QWebEngineView *v = views_.value(activeId_);
        if (!v || !buttonView_) return;
        // Titik di bawah tombol W: latar yang benar-benar di
        // belakang glyph, bukan body (sering transparan, isi
        // halaman menggambar latarnya di div dalam — probe lama
        // balik -1, W putih terus di tema/halaman terang).
        QPoint c = buttonView_->geometry().center() - v->mapToGlobal(QPoint(0, 0));
        QString js = QString(
            "(function(x,y){function lum(c){var m=/rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)(?:,\\s*([0-9.]+))?\\)/.exec(c||'');"
            "if(!m||(m[4]!==undefined&&parseFloat(m[4])<0.05))return -1;"
            "return Math.round((0.2126*m[1]+0.7152*m[2]+0.0722*m[3])/255*1000)}"
            "var el=document.elementFromPoint(x,y);"
            "while(el){var l=lum(getComputedStyle(el).backgroundColor);if(l>=0)return l;el=el.parentElement}"
            "var l2=lum(getComputedStyle(document.documentElement).backgroundColor);if(l2>=0)return l2;"
            "var meta=document.querySelector('meta[name=theme-color]');"
            "if(meta){var h=/^#([0-9a-f]{6})$/i.exec(meta.content||'');"
            "if(h){var n=parseInt(h[1],16);return Math.round((0.2126*(n>>16&255)+0.7152*(n>>8&255)+0.0722*(n&255))/255*1000)}}"
            "return -1})(%1,%2)").arg(c.x()).arg(c.y());
        v->page()->runJavaScript(js,
            [this, v](const QVariant &r) {
                if (views_.value(activeId_) != v) return;
                double lum = r.toDouble();
                if (lum >= 0 && qAbs(lum - pageBgLum_) > 1) {
                    pageBgLum_ = lum; pushState();
                }
            });
    }
    // ----- state publik ke shell (bentuk sama public_state Tauri) -----
    QJsonObject publicState() {
        auto roster = accounts();
        QJsonArray accountsJson;
        QJsonObject avatars = state_["account_avatars"].toObject();
        QJsonObject autoAvatars = state_["account_auto_avatars"].toObject();
        QJsonArray unread = state_["unread"].toArray();
        for (auto &a : roster) {
            QJsonObject o{{"id", a.id}, {"name", a.name}, {"role", a.role},
                          {"shortRole", a.shortRole}, {"email", a.email}, {"url", a.url}, {"service", a.service},
                          {"custom", a.custom}, {"created", views_.contains(a.id)},
                          {"unread", unread.contains(a.id)}};
            o["manualAvatar"] = avatars.contains(a.id) ? QJsonValue(avatars[a.id]) : QJsonValue(QJsonValue::Null);
            o["autoAvatar"] = autoAvatarAllowed(a) && autoAvatars.contains(a.id)
                                  ? QJsonValue(autoAvatars[a.id].toObject()["data_url"]) : QJsonValue(QJsonValue::Null);
            o["avatar"] = avatars.contains(a.id) ? avatars[a.id] : o["autoAvatar"];
            accountsJson.append(o);
        }
        QJsonArray themes, styles, presets;
        for (int i = 0; i < 10; i++)
            themes.append(QJsonObject{{"name", THEMES[i].name}, {"swatch", resolvedTheme(i)}});
        for (auto *s : THEME_STYLES) styles.append(s);
        const QPair<const char *, const char *> presetList[] = {
            {"muse", "https://muse.ai"}, {"claude", "https://claude.ai"},
            {"chatgpt", "https://chatgpt.com"}, {"gemini", "https://gemini.google.com"},
            {"whatsapp", "https://web.whatsapp.com"}, {"crosswalk", "https://crosswalk.to/me"},
            {"perplexity", "https://www.perplexity.ai"}, {"grok", "https://grok.com"},
            {"custom", ""}};
        const char *labels[] = {"Muse", "Claude", "ChatGPT", "Gemini", "WhatsApp",
                                "Crosswalk", "Perplexity", "Grok", "Custom URL"};
        for (int i = 0; i < 9; i++)
            presets.append(QJsonObject{{"id", presetList[i].first}, {"label", labels[i]},
                                       {"url", presetList[i].second}});
        QString key = state_["talk_anon_key"].toString().trimmed();
        QString masked = key.isEmpty() ? "" : "••••••••" + key.right(4);
        QWebEngineView *active = views_.value(activeId_);
        return {{"version", VERSION},
                {"sessionsDir", profilesDir()},
                {"manifestUrl", MANIFEST_URL},
                {"activeId", activeId_},
                {"canGoBack", active && active->history()->canGoBack()},
                {"canGoForward", active && active->history()->canGoForward()},
                {"loading", false},
                {"overlayKind", overlayKind_.isEmpty() ? QJsonValue::Null : QJsonValue(overlayKind_)},
                {"notificationsEnabled", state_["notifications"].toBool(true)},
                {"memorySaverEnabled", state_["memory_saver"].toBool(true)},
                {"openLinksExternal", state_["open_links_external"].toBool(false)},
                {"language", state_["language"].toString("id")=="en"?"en":"id"},
                {"theme", qBound(0, state_["theme"].toInt(), 9)},
                {"themeStyle", qBound(0, state_["theme_style"].toInt(), 5)},
                {"themeStyles", styles},
                {"themeColors", resolvedTheme(state_["theme"].toInt())},
                {"themes", themes},
                {"talk", QJsonObject{{"url", state_["talk_url"].toString(DEFAULT_TALK_URL)},
                                     {"anonKeyMasked", masked},
                                     {"configured", !key.isEmpty()}}},
                {"unread", unread},
                {"hasUnread", !unread.isEmpty()},
                {"pageBgLum", pageBgLum_ < 0 ? QJsonValue::Null
                                             : QJsonValue(pageBgLum_)},
                {"presets", presets},
                {"shortcutHint", QString("Ctrl+1 sampai %1 pindah tab, Ctrl+, Pengaturan, "
                                          "Ctrl+scroll/+/-/0 zoom. "
                                          "Login tiap tab sekali, sesi tersimpan di laptop ini.")
                                      .arg(qMin(9, int(roster.size())))},
                {"hiddenBuiltins", hiddenBuiltins()},
                {"downloads", downloadsJson()},
                {"downloadDir", downloadDir()},
                {"accounts", accountsJson}};
    }
    void emitTo(QWebEngineView *view, const QString &event, const QJsonValue &payload) {
        if (!view) return;
        QString json = QString::fromUtf8(
            QJsonDocument(QJsonArray{payload}).toJson(QJsonDocument::Compact));
        json = json.mid(1, json.size() - 2);
        view->page()->runJavaScript(
            QString("window.__wannaEvent&&__wannaEvent(\"%1\",%2)").arg(event, json));
    }
    void pushState() {
        QJsonObject s = publicState();
        for (auto *v : {buttonView_, overlayView_, popoutView_}) emitTo(v, "state", s);
    }
    void resolve(QWebEngineView *view, int id, bool ok, const QJsonValue &payload) {
        QString json = QString::fromUtf8(
            QJsonDocument(QJsonArray{payload}).toJson(QJsonDocument::Compact));
        json = json.mid(1, json.size() - 2);
        view->page()->runJavaScript(
            QString("window.__wannaResolve&&__wannaResolve(%1,%2,%3)")
                .arg(id).arg(ok ? "true" : "false").arg(json));
    }

    // ----- perintah dari shell -----
    // Fallback salin native untuk Talk lokal saja: whitelist satu perintah,
    // teks dibatasi, tidak ada perintah lain yang bisa dipicu dari Talk.
    // Unduhan lampiran Talk, dipakai dua jalur: perintah console
    // __WANNA_CMD__{"cmd":"download"} dari Talk JS, dan "Simpan
    // gambar" dari menu konteks Qt (klik kanan gambar — jalur yang
    // pasti, karena klik gambar di Talk membuka popup gambar polos
    // tanpa tombol unduh). Satu jalur QNAM yang sama ke folder
    // Unduhan + panel Unduhan + popout selesai/gagal.
    void queueTalkDownload(const QUrl &url, const QString &suggestedName) {
        QString name = QFileInfo(suggestedName).fileName();
        if (name.isEmpty()) name = url.fileName();
        if (name.isEmpty()) name = "file";
        QString dir = downloadDir();
        QDir().mkpath(dir);
        QString target = dir + "/" + name;
        for (int i = 1; QFileInfo::exists(target); i++) {
            QFileInfo fi(name);
            target = QString("%1/%2 (%3).%4").arg(dir, fi.completeBaseName()).arg(i).arg(fi.suffix());
        }
        QString id = QString("dl%1").arg(++downloadSeq_);
        downloads_[id] = {"talk", QFileInfo(target).fileName(), target,
                          "progress", 0, 0,
                          QDateTime::currentMSecsSinceEpoch()};
        persistDownloads();
        pushState();
        QNetworkRequest nr(url);
        nr.setAttribute(QNetworkRequest::RedirectPolicyAttribute,
                        QNetworkRequest::NoLessSafeRedirectPolicy);
        auto *reply = net_.get(nr);
        connect(reply, &QNetworkReply::finished, this, [this, reply, id, target] {
            reply->deleteLater();
            QByteArray bytes = reply->readAll();
            bool ok = reply->error() == QNetworkReply::NoError && !bytes.isEmpty();
            if (ok) {
                QFile f(target);
                ok = f.open(QIODevice::WriteOnly) && f.write(bytes) == bytes.size();
                f.close();
            }
            if (!ok) QFile::remove(target);
            downloads_[id].state = ok ? "done" : "failed";
            downloads_[id].received = ok ? bytes.size() : 0;
            downloads_[id].total = ok ? bytes.size() : 0;
            persistDownloads();
            pushState();
            QJsonObject d{{"id", id}, {"filename", downloads_[id].filename},
                          {"state", downloads_[id].state},
                          {"received", double(downloads_[id].received)},
                          {"total", double(downloads_[id].total)}};
            writeVideoDiag("talk", QString("download-finish id=%1 state=%2 target=%3")
                               .arg(id, downloads_[id].state, target));
            showPopout(findAccount("talk"), ok ? "Unduhan selesai" : "Unduhan gagal", d);
        });
    }
    void onTalkConsole(const QString &msg) {
        const QString prefix = "__WANNA_CMD__";
        if (!msg.startsWith(prefix)) return;
        QJsonObject req = QJsonDocument::fromJson(msg.mid(prefix.size()).toUtf8()).object();
        QString cmd = req["cmd"].toString();
        // Jejak di %TEMP%\wanna-video-diag.log (1.0.55): jembatan
        // console Talk→shell belum pernah terbukti jalan di laptop
        // (copy_text lewat jalur yang sama belum pernah ada verdict),
        // jadi tiap perintah dicatat — kalau klik unduh tidak
        // meninggalkan baris di sini, pesannya tidak sampai ke shell.
        writeVideoDiag("talk", "talk-cmd=" + cmd);
        if (cmd.isEmpty()) {
            writeVideoDiag("talk", "talk-cmd-empty msg=" + msg.left(200));
            return;
        }
        if (cmd == "copy_text") {
            QString text = req["args"].toObject()["text"].toString().left(100000);
            if (!text.isEmpty()) QGuiApplication::clipboard()->setText(text);
            return;
        }
        if (cmd == "download") {
            // 1.0.54: unduhan lampiran Talk — Talk JS mengirim URL+nama
            // (fetch+blob+klik anchor TIDAK memicu unduhan di WebEngine,
            // dibuktikan laporan 2026-12-15, di Qt maupun APK),
            // jadi shell yang mengunduh langsung via QNetworkAccessManager
            // ke folder Unduhan dan masuk panel Unduhan seperti biasa.
            QJsonObject args = req["args"].toObject();
            QUrl url(args["url"].toString());
            writeVideoDiag("talk", QString("download-req scheme=%1 host=%2 name=%3")
                               .arg(url.scheme(), url.host(), args["name"].toString()));
            if (url.scheme() != "http" && url.scheme() != "https") {
                writeVideoDiag("talk", "download-reject scheme=" + url.scheme() +
                               " url=" + args["url"].toString().left(200));
                return;
            }
            queueTalkDownload(url, args["name"].toString());
            return;
        }
    }
    void onShellConsole(QWebEngineView *view, const QString &msg) {
        const QString prefix = "__WANNA_CMD__";
        if (!msg.startsWith(prefix)) return;
        QJsonObject req = QJsonDocument::fromJson(msg.mid(prefix.size()).toUtf8()).object();
        int id = req["id"].toInt();
        QString cmd = req["cmd"].toString();
        QJsonObject args = req["args"].toObject();
        auto ok = [&](const QJsonValue &v = QJsonObject{{"ok", true}}) { resolve(view, id, true, v); };
        auto fail = [&](const QString &e) { resolve(view, id, false, e); };

        if (cmd == "get_state") { ok(publicState()); return; }
        if (cmd == "copy_text") {
            QString text = args["text"].toString().left(100000);
            if (!text.isEmpty()) QGuiApplication::clipboard()->setText(text);
            ok(); return;
        }
        if (cmd == "switch_account") { switchAccount(args["id"].toString()); closeOverlay(); ok(); return; }
        if (cmd == "toggle_overlay") { toggleOverlay(args["kind"].toString("agents")); ok(); return; }
        if (cmd == "close_overlay") { closeOverlay(); ok(); return; }
        if (cmd == "move_button") {
            QPoint bp = buttonPos() + QPoint(args["dx"].toInt(), args["dy"].toInt());
            bp.setX(qBound(0, bp.x(), qMax(0, width() - 56)));
            bp.setY(qBound(0, bp.y(), qMax(0, height() - 56)));
            state_["button_pos"] = QJsonArray{bp.x(), bp.y()};
            layoutShell();
            saveState();
            ok(); return;
        }
        if (cmd == "nav") {
            auto *v = views_.value(activeId_);
            if (v) {
                QString a = args["action"].toString();
                if (a == "back") v->back();
                else if (a == "forward") v->forward();
                else if (a == "reload") v->reload();
            }
            ok(); return;
        }
        if (cmd == "open_external") {
            auto *v = views_.value(activeId_);
            if (v) QDesktopServices::openUrl(v->url());
            ok(); return;
        }
        if (cmd == "set_notifications") {
            state_["notifications"] = args["enabled"].toBool();
            saveState(); pushState(); ok(); return;
        }
        if (cmd == "set_memory_saver") {
            state_["memory_saver"] = args["enabled"].toBool();
            saveState(); pushState(); ok(); return;
        }
        if (cmd == "set_open_links_external") { state_["open_links_external"]=args["enabled"].toBool(); saveState(); pushState(); ok(); return; }
        if (cmd == "dismiss_popout") { QString did=args["downloadId"].toString(); if(!did.isEmpty()) dismissedDownloads_.insert(did); hidePopout(); ok(); return; }
        if (cmd == "close_agent") { closeView(args["id"].toString()); ok(); return; }
        if (cmd == "set_theme" || cmd == "set_theme_style") {
            state_[cmd == "set_theme" ? "theme" : "theme_style"] = args["index"].toInt(); layoutShell();
            saveState(); pushState(); reloadTalkTheme(); ok(); return;
        }
        if (cmd == "set_language") {
            state_["language"] = args["language"].toString()=="en" ? "en" : "id";
            layoutShell();
            saveState(); pushState(); reloadTalkTheme(); ok(); return;
        }
        if (cmd == "set_talk_config") {
            QString url = args["url"].toString().trimmed();
            while (url.endsWith('/')) url.chop(1);
            if (!url.isEmpty()) state_["talk_url"] = url;
            if (args["clearAnonKey"].toBool()) state_["talk_anon_key"] = "";
            else if (!args["anonKey"].isNull()) {
                QString key = args["anonKey"].toString().trimmed();
                if (key.startsWith("sb_secret_") || key.contains("service_role")) {
                    ok(QJsonObject{{"ok", false},
                                   {"error", "Itu secret/service_role key. Pakai anon/publishable key saja."}});
                    return;
                }
                if (!key.isEmpty()) state_["talk_anon_key"] = key;
            }
            saveState(); pushState();
            if (views_.contains("talk")) views_["talk"]->load(QUrl(talkLaunchUrl()));
            ok(); return;
        }
        if (cmd == "rename_account") {
            QString name = args["name"].toString().trimmed().left(40);
            if (name.isEmpty()) { ok(QJsonObject{{"ok", false}, {"error", "Nama kosong."}}); return; }
            QJsonObject names = state_["account_names"].toObject();
            names[args["id"].toString()] = name;
            state_["account_names"] = names;
            if (!args["note"].isNull()) {
                QJsonObject notes = state_["account_notes"].toObject();
                QString note = args["note"].toString().trimmed().left(40);
                if (note.isEmpty()) notes.remove(args["id"].toString());
                else notes[args["id"].toString()] = note;
                state_["account_notes"] = notes;
            }
            if (!args["email"].isNull()) {
                QJsonObject emails = state_["account_emails"].toObject();
                QString email = args["email"].toString().trimmed().left(80);
                if (email.isEmpty()) emails.remove(args["id"].toString());
                else emails[args["id"].toString()] = email;
                state_["account_emails"] = emails;
            }
            saveState(); pushState();
            // Nama baru = kunci autosync foto ke Talk berubah.
            if (views_.contains("talk")) views_["talk"]->load(QUrl(talkLaunchUrl()));
            ok(); return;
        }
        if (cmd == "set_account_avatar") {
            QJsonObject avatars = state_["account_avatars"].toObject();
            if (args["avatar"].isNull()) avatars.remove(args["id"].toString());
            else avatars[args["id"].toString()] = args["avatar"];
            state_["account_avatars"] = avatars;
            saveState(); pushState();
            // Foto baru langsung disync ke Talk, tidak menunggu restart.
            if (views_.contains("talk")) views_["talk"]->load(QUrl(talkLaunchUrl()));
            ok(); return;
        }
        if (cmd == "add_custom_account" || cmd == "update_custom_account") {
            QJsonObject input = args["input"].toObject();
            QString name = input["name"].toString().trimmed().left(40);
            QString url = input["url"].toString().trimmed();
            if (!url.startsWith("http")) url = "https://" + url;
            if (name.isEmpty() || !QUrl(url).isValid() || QUrl(url).host().isEmpty()) {
                ok(QJsonObject{{"ok", false}, {"error", "Nama/URL tidak valid."}});
                return;
            }
            QJsonArray customs = state_["custom_accounts"].toArray();
            QString accountId = args["id"].toString();
            QString note = input["note"].toString().trimmed().left(40);
            if (cmd == "add_custom_account") {
                if (customs.size() >= 30) {
                    ok(QJsonObject{{"ok", false}, {"error", "Maksimal 30 agent custom."}});
                    return;
                }
                accountId = "custom-" + QString::number(
                    QRandomGenerator::global()->generate64(), 36).left(12);
                customs.append(QJsonObject{{"id", accountId}, {"name", name}, {"url", url},
                                           {"note", note},
                                           {"service", input["preset"].toString("custom")}});
            } else {
                for (int i = 0; i < customs.size(); i++) {
                    QJsonObject c = customs[i].toObject();
                    if (c["id"].toString() == accountId) {
                        c["name"] = name; c["url"] = url; c["note"] = note;
                        c["service"] = input["preset"].toString(c["service"].toString());
                        customs[i] = c;
                    }
                }
            }
            state_["custom_accounts"] = customs;
            {
                QJsonObject notes = state_["account_notes"].toObject();
                if (note.isEmpty()) notes.remove(accountId);
                else notes[accountId] = note;
                state_["account_notes"] = notes;
            }
            {
                QJsonObject emails = state_["account_emails"].toObject();
                QString email = input["email"].toString().trimmed().left(80);
                if (email.isEmpty()) emails.remove(accountId);
                else emails[accountId] = email;
                state_["account_emails"] = emails;
            }
            saveState(); pushState();
            if (cmd == "add_custom_account") { switchAccount(accountId); closeOverlay(); }
            ok(QJsonObject{{"ok", true}, {"id", accountId}});
            return;
        }
        if (cmd == "reorder_accounts") {
            QStringList ids;
            for (auto v : args["ids"].toArray()) ids.append(v.toString());
            auto roster = accounts();
            QSet<QString> visible, given(ids.begin(), ids.end());
            for (auto &a : roster) visible.insert(a.id);
            if (given != visible || ids.size() != roster.size()) {
                ok(QJsonObject{{"ok", false}, {"error", "Urutan tidak cocok."}});
                return;
            }
            // Ganti sub-urutan terlihat di account_order penuh supaya
            // posisi agent tersembunyi tetap saat ditambah lagi.
            QJsonArray full = state_["account_order"].toArray();
            QStringList merged;
            int next = 0;
            for (auto v : full) {
                QString id = v.toString();
                merged.append(visible.contains(id) ? ids[next++] : id);
            }
            while (next < ids.size()) merged.append(ids[next++]);
            QJsonArray arr;
            for (auto &id : merged) arr.append(id);
            state_["account_order"] = arr;
            saveState(); pushState(); ok(); return;
        }
        if (cmd == "hide_builtin_account") {
            QString accountId = args["id"].toString();
            auto roster = accounts();
            bool found = false;
            for (auto &a : roster) found |= (a.id == accountId && !a.custom);
            if (!found) {
                ok(QJsonObject{{"ok", false}, {"error", "Agent bawaan tidak ditemukan."}});
                return;
            }
            if (roster.size() <= 1) {
                ok(QJsonObject{{"ok", false},
                               {"error", "Minimal satu agent harus tetap di daftar."}});
                return;
            }
            QJsonArray hidden = state_["hidden_builtin"].toArray();
            if (!hidden.contains(accountId)) hidden.append(accountId);
            state_["hidden_builtin"] = hidden;
            // Sesi login tidak dihapus; view tetap hidup, hanya
            // keluar dari daftar. Aktif -> pindah yang terlihat pertama.
            if (activeId_ == accountId) {
                for (auto &a : roster)
                    if (a.id != accountId) { switchAccount(a.id); break; }
            }
            saveState(); pushState(); ok(); return;
        }
        if (cmd == "restore_builtin_account") {
            QString accountId = args["id"].toString();
            QJsonArray kept;
            for (auto v : state_["hidden_builtin"].toArray())
                if (v.toString() != accountId) kept.append(v);
            state_["hidden_builtin"] = kept;
            saveState(); pushState(); ok(); return;
        }
        if (cmd == "delete_custom_account") {
            QString accountId = args["id"].toString();
            QJsonArray customs, kept;
            customs = state_["custom_accounts"].toArray();
            for (auto v : customs)
                if (v.toObject()["id"].toString() != accountId) kept.append(v);
            state_["custom_accounts"] = kept;
            {
                QJsonObject zoom = state_["zoom"].toObject();
                zoom.remove(accountId);
                state_["zoom"] = zoom;
            }
            {
                QJsonObject notes = state_["account_notes"].toObject();
                notes.remove(accountId);
                state_["account_notes"] = notes;
            }
            if (activeId_ == accountId) {
                auto rest = accounts();
                switchAccount(rest.isEmpty() ? QString("talk") : rest.first().id);
            }
            closeView(accountId);
            if (args["deleteSession"].toBool()) {
                if (profiles_.contains(accountId)) {
                    profiles_[accountId]->clearAllVisitedLinks();
                    profiles_.take(accountId)->deleteLater();
                }
                QDir(profilesDir() + "/" + accountId).removeRecursively();
            }
            saveState(); pushState(); ok(); return;
        }
        if (cmd == "open_download") {
            auto rec = downloads_.value(args["id"].toString());
            if (!rec.path.isEmpty()) {
                if (args["target"].toString() == "folder") {
                    // Buka lokasi file: Explorer menyorot file-nya;
                    // file sudah hilang -> foldernya saja.
#ifdef Q_OS_WIN
                    if (QFileInfo::exists(rec.path))
                        QProcess::startDetached(
                            "explorer.exe",
                            {"/select,", QDir::toNativeSeparators(rec.path)});
                    else
#endif
                        QDesktopServices::openUrl(QUrl::fromLocalFile(
                            QFileInfo(rec.path).absolutePath()));
                } else if (QFileInfo::exists(rec.path)) {
                    QDesktopServices::openUrl(QUrl::fromLocalFile(rec.path));
                }
            }
            ok(); return;
        }
        if (cmd == "choose_download_dir") {
            QString picked = QFileDialog::getExistingDirectory(
                this, "Folder tujuan unduhan", downloadDir());
            if (!picked.isEmpty()) {
                state_["download_dir"] = picked;
                saveState();
                pushState();
            }
            ok(QJsonObject{{"ok", true}, {"downloadDir", downloadDir()}});
            return;
        }
        if (cmd == "check_update") { checkUpdate(view, id); return; }
        if (cmd == "apply_update") { applyUpdate(view, id); return; }
        fail("Perintah tidak dikenal: " + cmd);
    }
    void reloadTalkTheme() {
        // Tema Talk autosync lewat fragment; muat ulang hanya tab Talk.
        if (views_.contains("talk")) views_["talk"]->load(QUrl(talkLaunchUrl()));
    }

    // ----- updater Qt (manifest TERPISAH dari Tauri, sha256 wajib cocok) -----
    void checkUpdate(QWebEngineView *view, int id) {
        auto *reply = net_.get(QNetworkRequest(QUrl(MANIFEST_URL)));
        connect(reply, &QNetworkReply::finished, this, [this, view, id, reply] {
            reply->deleteLater();
            if (reply->error() != QNetworkReply::NoError) {
                resolve(view, id, true,
                        QJsonObject{{"ok", false}, {"error", "Gagal cek update: " + reply->errorString()}});
                return;
            }
            updateManifest_ = QJsonDocument::fromJson(reply->readAll()).object();
            if (updateManifest_["channel"].toString() != "qt") {
                updateManifest_ = QJsonObject{};
                resolve(view, id, true,
                        QJsonObject{{"ok", true},
                                    {"status", "latest"},
                                    {"manifest", QJsonObject{{"version", VERSION},
                                                             {"channel", "qt"},
                                                             {"notes", "Belum ada rilis Qt baru."}}}});
                return;
            }
            QString latest = updateManifest_["version"].toString();
            bool available = !latest.isEmpty() && latest != VERSION &&
                             QVersionNumber::fromString(latest) >
                                 QVersionNumber::fromString(QString(VERSION).section('-', 0, 0));
            resolve(view, id, true,
                    QJsonObject{{"ok", true},
                                {"status", available ? "available" : "latest"},
                                {"manifest", updateManifest_}});
        });
    }
    void applyUpdate(QWebEngineView *view, int id) {
        if (updateManifest_["channel"].toString() != "qt") {
            resolve(view, id, true,
                    QJsonObject{{"ok", false}, {"error", "Belum ada update Qt."}});
            return;
        }
        QString url = updateManifest_["installer_url"].toString();
        QString sha = updateManifest_["sha256"].toString().toLower();
        if (url.isEmpty() || sha.isEmpty()) {
            resolve(view, id, true,
                    QJsonObject{{"ok", false}, {"error", "Manifest update tidak lengkap."}});
            return;
        }
        auto *reply = net_.get(QNetworkRequest(QUrl(url)));
        connect(reply, &QNetworkReply::finished, this, [this, view, id, reply, sha] {
            reply->deleteLater();
            QByteArray bytes = reply->readAll();
            QString actual = QCryptographicHash::hash(bytes, QCryptographicHash::Sha256).toHex();
            if (reply->error() != QNetworkReply::NoError || actual != sha) {
                resolve(view, id, true,
                        QJsonObject{{"ok", false},
                                    {"error", "File update tidak cocok (sha256), dibatalkan."}});
                return;
            }
            QString path = QStandardPaths::writableLocation(QStandardPaths::TempLocation) +
                           "/Wanna-Setup-update.exe";
            QFile f(path);
            if (!f.open(QIODevice::WriteOnly) || f.write(bytes) != bytes.size()) {
                resolve(view, id, true,
                        QJsonObject{{"ok", false}, {"error", "Gagal menyimpan installer."}});
                return;
            }
            f.close();
            resolve(view, id, true,
                    QJsonObject{{"ok", true}, {"message", "Update dipasang, app dibuka lagi."}});
            QProcess::startDetached(path, {"/S"});
            QTimer::singleShot(800, qApp, &QCoreApplication::quit);
        });
    }

    // ----- bounds jendela -----
    void restoreBounds() {
        QJsonObject b = state_["bounds"].toObject();
        if (b.contains("width"))
            setGeometry(b["x"].toInt(), b["y"].toInt(), b["width"].toInt(), b["height"].toInt());
        if (state_["maximized"].toBool()) showMaximized();
    }
    void saveBoundsSoon() {
        if (!boundsTimer_) {
            boundsTimer_ = new QTimer(this);
            boundsTimer_->setSingleShot(true);
            connect(boundsTimer_, &QTimer::timeout, this, [this] {
                if (!isMaximized())
                    state_["bounds"] = QJsonObject{{"x", x()}, {"y", y()},
                                                   {"width", width()}, {"height", height()}};
                state_["maximized"] = isMaximized();
                saveState();
            });
        }
        boundsTimer_->start(600);
    }
};

static void logToFile(QtMsgType, const QMessageLogContext &, const QString &msg) {
    QString dir = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    QDir().mkpath(dir);
    QFile f(dir + "/qt.log");
    if (f.open(QIODevice::Append | QIODevice::Text))
        f.write((QDateTime::currentDateTime().toString(Qt::ISODate) + " " + msg + "\n").toUtf8());
    fprintf(stderr, "%s\n", qPrintable(msg));
}

int main(int argc, char *argv[]) {
    // Renderer kosong di sebagian GPU/driver Windows: matikan GPU
    // sandbox + pakai rendering aman. Bisa ditimpa env pengguna.
    if (!qEnvironmentVariableIsSet("QTWEBENGINE_CHROMIUM_FLAGS"))
        qputenv("QTWEBENGINE_CHROMIUM_FLAGS", "--disable-gpu-sandbox --disable-software-rasterizer=false");
    qInstallMessageHandler(logToFile);
    // Skema lokal harus terdaftar sebelum QApplication dibuat.
    QWebEngineUrlScheme scheme("wanna");
    scheme.setSyntax(QWebEngineUrlScheme::Syntax::Host);
    scheme.setFlags(QWebEngineUrlScheme::SecureScheme |
                    QWebEngineUrlScheme::LocalAccessAllowed |
                    QWebEngineUrlScheme::CorsEnabled |
                    QWebEngineUrlScheme::FetchApiAllowed);
    QWebEngineUrlScheme::registerScheme(scheme);

    QApplication app(argc, argv);
    app.setOrganizationName("Wanna");
    app.setApplicationName("Wanna");
    app.setApplicationVersion(VERSION);
#ifdef Q_OS_WIN
    // AppUserModelID eksplisit sebelum window pertama dibuat:
    // taskbar mengelompokkan + mengambil ikon dari identitas ini,
    // bukan menebak dari shortcut pin lama runtime sebelumnya
    // (Tauri/Electron) yang ikonnya generik.
    SetCurrentProcessExplicitAppUserModelID(L"id.wannatalk");
#endif
    // Ikon jendela/taskbar/tray = logo W resmi multi-ukuran dari
    // resource tertanam (ikon file exe lewat src/app.rc ID 1).
    // Satu PNG 512 saja bisa diskala kasar/gagal di ukuran kecil,
    // jadi tiap ukuran taskbar/Alt-Tab didaftarkan eksplisit.
    QIcon appIcon;
    const QPixmap brand(QStringLiteral(":/frontend/assets/brand/wanna-w.png"));
    for (int size : {16, 24, 32, 48, 64, 128, 256})
        appIcon.addPixmap(brand.scaled(size, size,
            Qt::IgnoreAspectRatio, Qt::SmoothTransformation));
    app.setWindowIcon(appIcon);
    MainWindow window;
    window.show();
    return app.exec();
}
