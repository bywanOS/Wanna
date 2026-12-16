package id.wannatalk;

import android.app.Activity;
import android.app.Application;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentProvider;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.IntentFilter;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.view.View;
import android.view.ViewGroup;
import android.net.http.SslError;
import android.webkit.ConsoleMessage;
import android.webkit.PermissionRequest;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// Wanna Android: satu jendela, daftar agent popup, tiap agent WebView
// sendiri di proses terpisah dengan folder data WebView sendiri
// (setDataDirectorySuffix), jadi sesi benar-benar terpisah walau WebView
// tablet tidak mendukung multi-profile. Grup dan Muse berbagi profil wanna karena
// panel grup adalah Space di akun Muse. Login email/kode per agent; tombol
// Google di WebView tertanam biasanya ditolak Google. Tidak ada impor
// cookie, auto-typing, scraping, atau auto-approve.
//
// 2.1.0: agent kustom (akun/AI tambahan) lewat tombol + di daftar agent.
// Android tidak bisa membuat proses baru saat runtime, jadi ada 12 slot
// generik yang dideklarasikan di manifest (:custom0..:custom11, activity
// Custom0Activity..Custom11Activity). Tiap slot yang terpakai adalah satu
// agent kustom dengan proses + folder sesi sendiri, jadi akun kedua di
// layanan yang sama tetap terpisah total. Slot yang dihapus bisa dipakai
// lagi; generasi slot naik dan folder sesinya berganti
// (custom<slot>_g<generasi>), jadi agent baru di slot lama mulai dari
// login kosong dan sesi agent yang dihapus tidak pernah dipakai lagi.
//
// 2.11.0: agent bawaan Talk (ruang grup realtime Wanna) di
// proses + folder sesi sendiri (:talk / suffix "talk"), pola sama
// seperti WhatsApp. Halaman Talk di-host statis di
// aset lokal terbundel (assets/talk); Project URL + anon key Supabase diisi
// sekali di Pengaturan (tampil ter-mask), disimpan di
// files/talk-config.txt, dan diteruskan ke halaman lewat fragment
// URL (#url=..&key=..) sekali muat — halaman menyimpannya di
// localStorage profil talk lalu membersihkan fragment. Anon key
// tidak di-hardcode di APK dan tidak ditulis ke log. Tab Talk
// memakai konfigurasi WebView umum non-Muse; konfigurasi tab Muse
// persis 1.9.0 tidak disentuh. Gaya tema baru Nebula (gradien
// ungu->teal, kartu kaca, pill putih) sejajar gaya lain.
public class MainActivity extends Activity {

    static final int CUSTOM_SLOTS = 12;
    static final int FIRST_CUSTOM = 7;
    // Talk (2.11.0) agent bawaan di indeks sesudah slot kustom,
    // BUKAN disisipkan di tengah: indeks 0..6 bawaan dan
    // 7..18 slot kustom (id notifikasi, PendingIntent, pemetaan
    // slot) tidak bergeser sama sekali.
    static final int TALK_INDEX = FIRST_CUSTOM + CUSTOM_SLOTS;
    static final int MAX_AGENTS = TALK_INDEX + 1;
    // Generasi slot kustom yang folder sesinya dipakai proses ini;
    // -1 untuk proses bawaan, 0 untuk slot yang belum ada definisinya.
    // Activity kustom membandingkan ini dengan generasi definisi
    // terkini: beda berarti slot sudah dihapus/dipakai ulang selagi
    // proses lama masih hidup, jadi proses harus dimulai ulang supaya
    // suffix folder sesi yang baru yang terpasang.
    static int processCustomGen = -1;

    // Folder data WebView per proses dipasang di Application.onCreate,
    // titik paling awal sebelum activity/WebView apa pun dibuat (pola
    // yang sama dengan app multi-account Muse yang Space-nya jalan di
    // MatePad). Nilai suffix = nama proses sesudah ':' yang sama
    // persis dengan nama profil lama (wanna/claude/chatgpt/
    // crosswalk/gemini/whatsapp/talk), jadi folder sesi tidak pindah dan
    // login tetap. WhatsApp (2.6.0) profil/proses sendiri: sesi QR
    // WhatsApp Web tidak berbagi folder dengan agent mana pun.
    // Slot kustom: suffix custom<slot>_g<generasi> dari definisi yang
    // tersimpan, jadi tiap pemakaian ulang slot dapat folder sesi baru.
    public static class AgentApplication extends Application {
        @Override public void onCreate() {
            super.onCreate();
            // Tentukan roster (fresh vs pengguna lama) SEBELUM
            // WebView/prefs apa pun dibuat proses ini, supaya
            // deteksi instalasi fresh tidak terkontaminasi state
            // yang baru dibuat sesi ini sendiri.
            ensureRosterMode(this);
            try {
                String proc = Application.getProcessName();
                int i = proc == null ? -1 : proc.indexOf(':');
                if (i >= 0 && i + 1 < proc.length()) {
                    String suffix = proc.substring(i + 1);
                    // Hanya profil agent yang dikenal (pola guard
                    // pembanding yang hanya menerima awalan acc_).
                    if (suffix.equals("wanna")
                            || suffix.equals("claude") || suffix.equals("chatgpt")
                            || suffix.equals("crosswalk") || suffix.equals("gemini")
                            || suffix.equals("whatsapp")
                            || suffix.equals("talk")) {
                        WebView.setDataDirectorySuffix(suffix);
                    } else if (suffix.startsWith("custom")) {
                        int slot = parseIntSafe(suffix.substring(6));
                        if (slot >= 0 && slot < CUSTOM_SLOTS
                                && suffix.equals("custom" + slot)) {
                            CustomDef def = readCustomDefs(this).get(slot);
                            if (def.present) {
                                processCustomGen = def.gen;
                                WebView.setDataDirectorySuffix(
                                    "custom" + slot + "_g" + def.gen);
                                cleanupStaleCustomData(this, slot, def.gen);
                            } else {
                                processCustomGen = 0;
                                WebView.setDataDirectorySuffix(
                                    "custom" + slot + "_unused");
                            }
                        }
                    }
                }
            } catch (Throwable ignored) { }
        }
    }

    // Folder sesi generasi lama slot ini sudah tidak dipakai proses
    // mana pun (nama proses slot ini hanya dimiliki proses ini, yang
    // sekarang memakai generasi terkini), jadi aman dibuang di latar
    // supaya sesi agent yang dihapus tidak menumpuk di tablet.
    static void cleanupStaleCustomData(Context ctx, int slot, int keepGen) {
        final File dataDir = ctx.getDataDir();
        final String prefix = "app_webview_custom" + slot + "_";
        final String keep = "app_webview_custom" + slot + "_g" + keepGen;
        new Thread(() -> {
            try {
                File[] kids = dataDir.listFiles();
                if (kids == null) return;
                for (File kid : kids) {
                    String name = kid.getName();
                    if (name.startsWith(prefix) && !name.equals(keep)) {
                        deleteRecursive(kid);
                    }
                }
            } catch (Throwable ignored) { }
        }).start();
    }
    static void deleteRecursive(File f) {
        try {
            if (f.isDirectory()) {
                File[] kids = f.listFiles();
                if (kids != null) for (File kid : kids) deleteRecursive(kid);
            }
            f.delete();
        } catch (Throwable ignored) { }
    }

    static final class Agent {
        final String id, name, role, url, profile, preset;
        String email = "";
        final int slot, gen;
        Agent(String id, String name, String role, String url, String profile) {
            this(id, name, role, url, profile, -1, 0, "");
        }
        Agent(String id, String name, String role, String url, String profile,
                int slot, int gen, String preset) {
            this.id = id; this.name = name; this.role = role; this.url = url;
            this.profile = profile; this.slot = slot; this.gen = gen;
            this.preset = preset;
        }
        boolean isCustom() { return slot >= 0; }
        // Tab Muse (bawaan maupun preset kustom Muse) memakai
        // konfigurasi WebView persis pembanding; layanan lain tidak.
        boolean isTalk() { return "talk".equals(id); }
        boolean isWhatsapp() {
            String host = hostOf(url);
            return "whatsapp".equals(profile)
                || (host != null && host.equals("web.whatsapp.com"));
        }
        boolean isMuse() {
            String host = hostOf(url);
            return profile.equals("wanna")
                || (host != null && (host.equals("muse.ai")
                    || host.endsWith(".muse.ai")));
        }
    }

    static String hostOf(String url) {
        try {
            String host = url == null ? null : Uri.parse(url).getHost();
            return host == null ? null : host.toLowerCase(Locale.US);
        } catch (Throwable e) {
            return null;
        }
    }

    // Preset layanan untuk form tambah/edit agent kustom.
    static final String[][] PRESETS = {
        {"muse", "Muse", "https://muse.ai"},
        {"claude", "Claude", "https://claude.ai"},
        {"chatgpt", "ChatGPT", "https://chatgpt.com"},
        {"gemini", "Gemini", "https://gemini.google.com"},
        {"whatsapp", "WhatsApp", "https://web.whatsapp.com"},
        {"crosswalk", "Crosswalk", "https://crosswalk.to/me"},
        {"perplexity", "Perplexity", "https://www.perplexity.ai"},
        {"grok", "Grok", "https://grok.com"},
        {"custom", "Kustom (URL sendiri)", ""},
    };
    static String presetLabel(String key) {
        for (String[] p : PRESETS) if (p[0].equals(key)) return p[1];
        return "Kustom";
    }
    static String presetKeyForUrl(String url) {
        String host = hostOf(url);
        if (host == null) return "custom";
        if (host.equals("muse.ai") || host.endsWith(".muse.ai")) return "muse";
        if (host.equals("claude.ai") || host.endsWith(".claude.ai")) return "claude";
        if (host.equals("chatgpt.com") || host.endsWith(".chatgpt.com")
                || host.equals("chat.openai.com")) return "chatgpt";
        if (host.equals("gemini.google.com")) return "gemini";
        if (host.equals("web.whatsapp.com")) return "whatsapp";
        if (host.equals("crosswalk.to") || host.endsWith(".crosswalk.to")) return "crosswalk";
        if (host.equals("perplexity.ai") || host.endsWith(".perplexity.ai")) return "perplexity";
        if (host.equals("grok.com") || host.endsWith(".grok.com")) return "grok";
        return "custom";
    }

    // Definisi agent kustom disimpan sebagai file kecil di
    // files/custom-agents.txt (satu folder app yang sama untuk semua
    // proses, pola yang sama dengan keadaan notifikasi): prefs
    // multi-proses tidak bisa diandalkan antar proses, sedangkan file
    // ini dibaca segar tiap kali dibutuhkan. Satu baris per slot:
    // slot \t generasi \t terpakai(0/1) \t preset \t nama \t url
    // (nama/url ter-encode). Baris slot yang dihapus tetap disimpan
    // sebagai penanda generasi supaya pemakaian ulang slot selalu
    // naik generasi dan dapat folder sesi baru.
    static final class CustomDef {
        int slot, gen;
        boolean present;
        String preset = "custom", name = "", url = "";
        CustomDef(int slot) { this.slot = slot; }
    }
    static File customFile(Context ctx) {
        return new File(ctx.getFilesDir(), "custom-agents.txt");
    }
    static List<CustomDef> readCustomDefs(Context ctx) {
        List<CustomDef> defs = new ArrayList<>();
        for (int s = 0; s < CUSTOM_SLOTS; s++) defs.add(new CustomDef(s));
        try (BufferedReader br = new BufferedReader(
                new FileReader(customFile(ctx)))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (parts.length < 6) continue;
                int slot = parseIntSafe(parts[0]);
                if (slot < 0 || slot >= CUSTOM_SLOTS) continue;
                CustomDef def = defs.get(slot);
                def.gen = parseIntSafe(parts[1]);
                def.present = "1".equals(parts[2]);
                def.preset = parts[3];
                def.name = URLDecoder.decode(parts[4], "UTF-8");
                def.url = URLDecoder.decode(parts[5], "UTF-8");
                if (def.name.trim().isEmpty() || def.url.trim().isEmpty()) {
                    def.present = false;
                }
            }
        } catch (Throwable ignored) { }
        return defs;
    }
    static boolean writeCustomDefs(Context ctx, List<CustomDef> defs) {
        try {
            StringBuilder sb = new StringBuilder();
            for (CustomDef def : defs) {
                sb.append(def.slot).append('\t')
                    .append(def.gen).append('\t')
                    .append(def.present ? '1' : '0').append('\t')
                    .append(def.preset).append('\t')
                    .append(URLEncoder.encode(def.name, "UTF-8")).append('\t')
                    .append(URLEncoder.encode(def.url, "UTF-8")).append('\n');
            }
            File dest = customFile(ctx);
            File tmp = new File(ctx.getFilesDir(),
                "custom-agents.txt.tmp-" + android.os.Process.myPid());
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(sb.toString().getBytes("UTF-8"));
            }
            if (!tmp.renameTo(dest)) {
                try (FileOutputStream fos = new FileOutputStream(dest)) {
                    fos.write(sb.toString().getBytes("UTF-8"));
                }
                tmp.delete();
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }



    // ---- Roster fresh vs pengguna lama (2.7.0) ----
    // Indeks/proses/suffix sesi TIDAK berubah sama sekali:
    // 0 grup, 1 muse, 2 claude, 3 chatgpt,
    // 4 crosswalk, 5 gemini, 6 whatsapp, 7..18 slot kustom,
    // 19 talk (2.11.0, ditambah di akhir, tampil paling atas).
    // Pengguna lama (ada state dari versi sebelumnya) melihat
    // roster persis seperti sebelumnya. Instalasi fresh hanya
    // melihat satu Muse (indeks 1, profil wanna) + Crosswalk
    // (indeks 4); layanan lain ditambah lewat tombol + sebagai
    // agent kustom di slot generik, sesi terpisah seperti biasa.
    // Keputusan disimpan sekali di files/roster-mode.txt pada
    // proses pertama yang jalan, sebelum WebView/prefs dibuat,
    // jadi update berikutnya tidak pernah mengubah roster.
    static Boolean freshInstallCache;
    static File rosterFile(Context ctx) {
        return new File(ctx.getFilesDir(), "roster-mode.txt");
    }
    static synchronized boolean ensureRosterMode(Context ctx) {
        if (freshInstallCache != null) return freshInstallCache;
        boolean fresh;
        try {
            File f = rosterFile(ctx);
            if (f.isFile()) {
                String v = readSmallFile(f).trim();
                fresh = !"existing".equals(v);
            } else {
                fresh = !hasPriorState(ctx);
                writeSmallFile(f, fresh ? "fresh" : "existing");
            }
        } catch (Throwable e) {
            // Gagal baca/tulis: anggap pengguna lama supaya roster
            // dan sesi yang ada tidak pernah disembunyikan.
            fresh = false;
        }
        freshInstallCache = fresh;
        return fresh;
    }
    // State dari versi sebelum 2.7.0: prefs, definisi kustom,
    // folder data WebView per profil, file notifikasi, database.
    // Instalasi fresh tidak punya satu pun saat proses pertama
    // jalan (roster ditentukan sebelum apa pun dibuat).
    static boolean hasPriorState(Context ctx) {
        try {
            File data = ctx.getDataDir();
            if (new File(data, "shared_prefs/wanna-talk.xml").isFile()) {
                return true;
            }
            File prefsDir = new File(data, "shared_prefs");
            String[] prefsKids = prefsDir.list();
            if (prefsKids != null && prefsKids.length > 0) return true;
            if (customFile(ctx).isFile()) return true;
            if (new File(ctx.getFilesDir(), "agent-names.txt").isFile()) {
                return true;
            }
            File notify = new File(ctx.getFilesDir(), "notify");
            String[] notifyKids = notify.list();
            if (notifyKids != null && notifyKids.length > 0) return true;
            String[] kids = data.list();
            if (kids != null) {
                for (String kid : kids) {
                    if (kid.startsWith("app_webview")) return true;
                }
            }
            File db = new File(data, "databases");
            String[] dbKids = db.list();
            if (dbKids != null && dbKids.length > 0) return true;
        } catch (Throwable ignored) { }
        return false;
    }
    static String readSmallFile(File f) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        } catch (Throwable ignored) { }
        return sb.toString();
    }
    static boolean writeSmallFile(File f, String value) {
        try {
            File tmp = new File(f.getParentFile(),
                f.getName() + ".tmp-" + android.os.Process.myPid());
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(value.getBytes("UTF-8"));
            }
            if (!tmp.renameTo(f)) {
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    fos.write(value.getBytes("UTF-8"));
                }
                tmp.delete();
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    // ---- Nama agent bawaan yang diganti pengguna (2.7.0) ----
    // Semua agent (termasuk bawaan) bisa diganti namanya; nama
    // kustom tetap di custom-agents.txt seperti sebelumnya.
    // Nama bawaan disimpan di files/agent-names.txt
    // (id \t nama ter-encode per baris) supaya terbaca segar
    // oleh semua proses, pola yang sama dengan definisi kustom.
    static File agentNamesFile(Context ctx) {
        return new File(ctx.getFilesDir(), "agent-names.txt");
    }
    static Map<String, String> readAgentNames(Context ctx) {
        Map<String, String> out = new HashMap<>();
        try (BufferedReader br = new BufferedReader(
                new FileReader(agentNamesFile(ctx)))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (parts.length < 2) continue;
                String name = URLDecoder.decode(parts[1], "UTF-8").trim();
                if (!name.isEmpty()) out.put(parts[0], name);
            }
        } catch (Throwable ignored) { }
        return out;
    }
    static boolean writeAgentName(Context ctx, String id, String name) {
        Map<String, String> names = readAgentNames(ctx);
        if (name == null || name.trim().isEmpty()) names.remove(id);
        else names.put(id, name.trim());
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : names.entrySet()) {
            try {
                sb.append(e.getKey()).append('\t')
                    .append(URLEncoder.encode(e.getValue(), "UTF-8"))
                    .append('\n');
            } catch (Throwable ignored) { }
        }
        return writeSmallFile(agentNamesFile(ctx), sb.toString());
    }

    // Keterangan opsional per agent (agent-notes.txt, format sama
    // dengan agent-names.txt, dibaca segar semua proses). Default
    // kosong = daftar bersih tanpa label bawaan; hanya keterangan
    // yang diisi pengguna di Edit yang tampil di bawah nama.
    static File agentNotesFile(Context ctx) {
        return new File(ctx.getFilesDir(), "agent-notes.txt");
    }
    static Map<String, String> readAgentNotes(Context ctx) {
        Map<String, String> out = new HashMap<>();
        try (BufferedReader br = new BufferedReader(
                new FileReader(agentNotesFile(ctx)))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (parts.length < 2) continue;
                String note = URLDecoder.decode(parts[1], "UTF-8").trim();
                if (note.length() > 40) note = note.substring(0, 40);
                if (!note.isEmpty()) out.put(parts[0], note);
            }
        } catch (Throwable ignored) { }
        return out;
    }
    static boolean writeAgentNote(Context ctx, String id, String note) {
        Map<String, String> notes = readAgentNotes(ctx);
        String clean = note == null ? "" : note.trim();
        if (clean.length() > 40) clean = clean.substring(0, 40);
        if (clean.isEmpty()) notes.remove(id);
        else notes.put(id, clean);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : notes.entrySet()) {
            try {
                sb.append(e.getKey()).append('\t')
                    .append(URLEncoder.encode(e.getValue(), "UTF-8"))
                    .append('\n');
            } catch (Throwable ignored) { }
        }
        return writeSmallFile(agentNotesFile(ctx), sb.toString());
    }

    // Email akun per agent (agent-emails.txt, pola agent-notes):
    // tampil di bawah nama kayak Google switcher, keterangan
    // jadi fallback. Diisi pengguna di Edit, tidak hardcode.
    static File agentEmailsFile(Context ctx) {
        return new File(ctx.getFilesDir(), "agent-emails.txt");
    }
    static Map<String, String> readAgentEmails(Context ctx) {
        Map<String, String> out = new HashMap<>();
        try (BufferedReader br = new BufferedReader(
                new FileReader(agentEmailsFile(ctx)))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (parts.length < 2) continue;
                String email = URLDecoder.decode(parts[1], "UTF-8").trim();
                if (email.length() > 80) email = email.substring(0, 80);
                if (!email.isEmpty()) out.put(parts[0], email);
            }
        } catch (Throwable ignored) { }
        return out;
    }
    static boolean writeAgentEmail(Context ctx, String id, String email) {
        Map<String, String> emails = readAgentEmails(ctx);
        String clean = email == null ? "" : email.trim();
        if (clean.length() > 80) clean = clean.substring(0, 80);
        if (clean.isEmpty()) emails.remove(id);
        else emails.put(id, clean);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : emails.entrySet()) {
            try {
                sb.append(e.getKey()).append('\t')
                    .append(URLEncoder.encode(e.getValue(), "UTF-8"))
                    .append('\n');
            } catch (Throwable ignored) { }
        }
        return writeSmallFile(agentEmailsFile(ctx), sb.toString());
    }

    // ---- Urutan + sembunyi agent bawaan (popout long-press) ----
    // 2026-12-08 18:41: profil bisa dihapus dengan gestur
    // menekan (long-press -> menu Hapus) dan urutannya bisa
    // didrag. Agent kustom dihapus beneran (deleteAgent); agent
    // bawaan (termasuk Talk) disembunyikan dari daftar, sesi
    // login TIDAK dihapus, bisa ditambah lagi lewat tombol +.
    // State di files/agent-roster.txt (dibaca segar semua proses,
    // pola agent-names.txt): baris "hidden\t<id bawaan>" dan satu
    // baris "order\t<key>\t<key>..." (key = id bawaan atau
    // custom<slot>-g<gen>). Minimal satu agent selalu tersisa:
    // UI menolak menyembunyikan yang terakhir dan agentIndices()
    // jatuh ke Talk bila file rusak/kosong total.
    static File agentRosterFile(Context ctx) {
        return new File(ctx.getFilesDir(), "agent-roster.txt");
    }
    static final class RosterState {
        final Set<String> hidden = new HashSet<>();
        final List<String> order = new ArrayList<>();
    }
    static RosterState readRosterState(Context ctx) {
        RosterState st = new RosterState();
        try (BufferedReader br = new BufferedReader(
                new FileReader(agentRosterFile(ctx)))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (parts.length < 2) continue;
                if ("hidden".equals(parts[0])) {
                    if (!parts[1].trim().isEmpty()) {
                        st.hidden.add(parts[1].trim());
                    }
                } else if ("order".equals(parts[0])) {
                    st.order.clear();
                    for (int i = 1; i < parts.length; i++) {
                        String k = parts[i].trim();
                        if (!k.isEmpty() && !st.order.contains(k)) {
                            st.order.add(k);
                        }
                    }
                }
            }
        } catch (Throwable ignored) { }
        return st;
    }
    static boolean writeRosterState(Context ctx, RosterState st) {
        StringBuilder sb = new StringBuilder();
        for (String id : st.hidden) {
            sb.append("hidden\t").append(id).append('\n');
        }
        if (!st.order.isEmpty()) {
            sb.append("order");
            for (String k : st.order) sb.append('\t').append(k);
            sb.append('\n');
        }
        return writeSmallFile(agentRosterFile(ctx), sb.toString());
    }
    // Logika murni (dites lokal): kunci terlihat = bawaan/kustom
    // yang ada, tanpa yang disembunyikan, urutan tersimpan dulu
    // lalu sisanya urutan bawaan. Duplikat dibuang.
    static List<String> rosterVisibleKeys(List<String> defaultKeys,
            List<String> savedOrder, Set<String> hiddenKeys) {
        List<String> out = new ArrayList<>();
        for (String k : savedOrder) {
            if (defaultKeys.contains(k) && !hiddenKeys.contains(k)
                    && !out.contains(k)) {
                out.add(k);
            }
        }
        for (String k : defaultKeys) {
            if (!hiddenKeys.contains(k) && !out.contains(k)) out.add(k);
        }
        return out;
    }
    static List<String> rosterMove(List<String> keys, int from, int to) {
        List<String> out = new ArrayList<>(keys);
        if (from < 0 || from >= out.size()
                || to < 0 || to >= out.size() || from == to) {
            return out;
        }
        String k = out.remove(from);
        out.add(to, k);
        return out;
    }
    // Simpan urutan terlihat baru tanpa kehilangan posisi agent
    // tersembunyi: sub-urutan terlihat di order lama diganti
    // urutan baru, kunci yang sudah tidak ada dibuang, kunci
    // terlihat yang belum tercatat ditambah di akhir.
    static List<String> rosterMergeOrder(List<String> savedOrder,
            List<String> visibleKeysNewOrder, Set<String> existingKeys) {
        List<String> out = new ArrayList<>();
        int vi = 0;
        for (String k : savedOrder) {
            if (!existingKeys.contains(k) || out.contains(k)) continue;
            if (visibleKeysNewOrder.contains(k)) {
                if (vi < visibleKeysNewOrder.size()) {
                    out.add(visibleKeysNewOrder.get(vi++));
                }
            } else {
                out.add(k);
            }
        }
        while (vi < visibleKeysNewOrder.size()) {
            String k = visibleKeysNewOrder.get(vi++);
            if (!out.contains(k)) out.add(k);
        }
        return out;
    }

    // Provider file update (pengganti FileProvider AndroidX, tanpa
    // dependensi tambahan): hanya menyajikan APK hasil unduhan di
    // cache/updates lewat content URI, read-only, tidak exported.
    public static class UpdateProvider extends ContentProvider {
        File fileFor(Uri uri) {
            String name = uri.getLastPathSegment();
            if (name == null) return null;
            name = new File(name).getName();
            if (!name.endsWith(".apk")) return null;
            return new File(new File(getContext().getCacheDir(), "updates"), name);
        }
        @Override public boolean onCreate() { return true; }
        @Override public ParcelFileDescriptor openFile(Uri uri, String mode)
                throws FileNotFoundException {
            File f = fileFor(uri);
            if (f == null || !f.isFile() || !"r".equals(mode)) {
                throw new FileNotFoundException(String.valueOf(uri));
            }
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        }
        @Override public Cursor query(Uri uri, String[] proj, String sel,
                String[] args, String sort) {
            File f = fileFor(uri);
            MatrixCursor c = new MatrixCursor(new String[]{
                OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            if (f != null && f.isFile()) c.addRow(new Object[]{f.getName(), f.length()});
            return c;
        }
        @Override public String getType(Uri uri) {
            return "application/vnd.android.package-archive";
        }
        @Override public Uri insert(Uri uri, ContentValues v) { return null; }
        @Override public int delete(Uri uri, String sel, String[] args) { return 0; }
        @Override public int update(Uri uri, ContentValues v, String sel, String[] args) { return 0; }
    }

    static final Agent[] AGENTS = {
        new Agent("grup", "Grup", "",
            "https://muse.ai/library/artifacts/agent-group-chat-bd2a89391db54301ab96b480cb4f73ab", "wanna"),
        new Agent("muse", "Muse", "", "https://muse.ai", "wanna"),
        new Agent("claude", "Claude", "", "https://claude.ai", "claude"),
        new Agent("chatgpt", "ChatGPT", "", "https://chatgpt.com", "chatgpt"),
        new Agent("crosswalk", "Crosswalk", "",
            "https://crosswalk.to/me#cw=wannabridge", "crosswalk"),
        new Agent("gemini", "Gemini", "",
            "https://gemini.google.com", "gemini"),
        new Agent("whatsapp", "WhatsApp", "",
            "https://web.whatsapp.com", "whatsapp"),
    };
    // Talk di luar AGENTS[0..6] supaya indeks lama tidak bergeser
    // (lihat TALK_INDEX). URL dasar tanpa kredensial; fragment
    // config ditambah effectiveUrl() saat config sudah diisi.
    static final Agent TALK_AGENT = new Agent("talk", "Talk",
        "",
        "file:///android_asset/talk/index.html", "talk");

    // Warna shell (popup/pengaturan/tombol/popout), bukan halaman
    // web agent. Diisi applyTheme() dari pilihan Pengaturan Tema.
    static int BLACK = Color.BLACK;
    static int RED = Color.rgb(0xE6, 0x1B, 0x1B);
    static int WHITE = Color.WHITE;
    static int GREY = Color.rgb(0xA8, 0xA8, 0xA8);
    static int DARK = Color.rgb(0x14, 0x14, 0x14);
    // {latar, aksen, teks, teks redup, permukaan}
    static final String[] THEME_NAMES = {
        "Hitam Merah Wanna", "Putih", "Kertas krem", "Samudra biru",
        "Hutan hijau", "Unggu", "Pink", "Kuning", "Abu",
        "Ikuti sistem",
    };
    // Gaya tema (2.5.0): lapis bentuk, terpisah dari warna di atas.
    // prefs "themeStyle" + "theme" disimpan sendiri-sendiri, jadi
    // kombinasi gaya x warna persisten dan ganti salah satu tidak
    // mereset yang lain.
    static final String[] STYLE_NAMES = {
        "Wanna Talk", "Rounded", "Glass", "Modern", "Nebula", "Muse",
    };
    static final int[][] THEMES = {
        {0x000000, 0xE61B1B, 0xFFFFFF, 0xA8A8A8, 0x141414},
        {0xFFFFFF, 0xE61B1B, 0x111111, 0x666666, 0xF0F0F0},
        {0xF5EFE0, 0xC0392B, 0x2B2118, 0x66553F, 0xEDE3D0},
        {0x06283D, 0x29B6F6, 0xFFFFFF, 0x9CC4D8, 0x0B3A56},
        {0x0E2417, 0x43A047, 0xFFFFFF, 0xA5C4AE, 0x173A26},
        {0x1E1033, 0x9C4DFF, 0xFFFFFF, 0xC3AEE0, 0x2C1A4A},
        {0x2B0F1E, 0xFF5C9E, 0xFFFFFF, 0xE0AEC4, 0x3D1830},
        {0xFFF8E1, 0xF9A825, 0x2B2118, 0x6E5F45, 0xFFF0C2},
        {0x1C1C1E, 0x9E9E9E, 0xFFFFFF, 0xB0B0B0, 0x2C2C2E},
        null, // Ikuti sistem: gelap -> Hitam Merah, terang -> Putih
    };
    static final String UPDATE_MANIFEST = "https://raw.githubusercontent.com/bywanOS/Wanna/main/android/update.json";
    static final String CURRENT_VERSION = "2.13.48";
    static final String UPDATE_AUTHORITY = "id.wannatalk.updateprovider";
    static final int FILE_CHOOSER = 41;
    static final int NOTIF_PERM = 42;
    static final int MEDIA_PERM = 43;
    static final int AVATAR_PICK = 44;
    static final int DOWNLOAD_DIR_PICK = 45;
    static final String ACTION_NOTIFY = "id.wannatalk.NOTIFY_SIGNAL";
    static final String ACTION_RESTART_CUSTOM = "id.wannatalk.RESTART_CUSTOM";
    static final String NOTIFY_CHANNEL = "agent_notifications";
    // Channel terpisah per jenis (2026-12-11): pengguna bisa
    // atur bunyi/getar per jenis di pengaturan sistem Android.
    // agent_notifications lama dipertahankan supaya pilihan sistem
    // yang sudah diatur pengguna tidak hilang.
    static final String NOTIFY_CHANNEL_TALK = "talk_messages";
    static final String NOTIFY_CHANNEL_DOWNLOAD = "downloads";
    static final String NOTIFY_CHANNEL_UPDATE = "app_updates";
    static final String NOTIFY_GROUP_AGENT = "wanna_agents";
    static final String NOTIFY_GROUP_TALK = "wanna_talk";
    static final String NOTIFY_GROUP_DOWNLOAD = "wanna_downloads";
    static final int NOTIFY_ID_AGENT_SUMMARY = 900;
    static final int NOTIFY_ID_DOWNLOAD_SUMMARY = 902;
    static final int NOTIFY_ID_UPDATE = 903;
    static final int NOTIFY_ID_DOWNLOAD_BASE = 1000;

    // Tiap agent activity sendiri di proses sendiri (lihat manifest);
    // Grup+Muse satu proses/folder sesi (profil wanna bersama), sisanya terpisah total.
    public static class MuseActivity extends MainActivity { @Override int fixedAgent() { return 1; } }
    public static class ClaudeActivity extends MainActivity { @Override int fixedAgent() { return 2; } }
    public static class ChatgptActivity extends MainActivity { @Override int fixedAgent() { return 3; } }
    public static class CrosswalkActivity extends MainActivity { @Override int fixedAgent() { return 4; } }
    public static class GeminiActivity extends MainActivity { @Override int fixedAgent() { return 5; } }
    public static class WhatsappActivity extends MainActivity { @Override int fixedAgent() { return 6; } }
    public static class TalkActivity extends MainActivity { @Override int fixedAgent() { return TALK_INDEX; } }
    // 12 slot kustom generik (manifest: :custom0..:custom11).
    public static class Custom0Activity extends MainActivity { @Override int fixedAgent() { return 7; } }
    public static class Custom1Activity extends MainActivity { @Override int fixedAgent() { return 8; } }
    public static class Custom2Activity extends MainActivity { @Override int fixedAgent() { return 9; } }
    public static class Custom3Activity extends MainActivity { @Override int fixedAgent() { return 10; } }
    public static class Custom4Activity extends MainActivity { @Override int fixedAgent() { return 11; } }
    public static class Custom5Activity extends MainActivity { @Override int fixedAgent() { return 12; } }
    public static class Custom6Activity extends MainActivity { @Override int fixedAgent() { return 13; } }
    public static class Custom7Activity extends MainActivity { @Override int fixedAgent() { return 14; } }
    public static class Custom8Activity extends MainActivity { @Override int fixedAgent() { return 15; } }
    public static class Custom9Activity extends MainActivity { @Override int fixedAgent() { return 16; } }
    public static class Custom10Activity extends MainActivity { @Override int fixedAgent() { return 17; } }
    public static class Custom11Activity extends MainActivity { @Override int fixedAgent() { return 18; } }
    static final Class<?>[] ACTIVITY = { MainActivity.class, MuseActivity.class,
        ClaudeActivity.class, ChatgptActivity.class,
        CrosswalkActivity.class, GeminiActivity.class, WhatsappActivity.class,
        Custom0Activity.class, Custom1Activity.class, Custom2Activity.class,
        Custom3Activity.class, Custom4Activity.class, Custom5Activity.class,
        Custom6Activity.class, Custom7Activity.class, Custom8Activity.class,
        Custom9Activity.class, Custom10Activity.class, Custom11Activity.class,
        TalkActivity.class };
    int fixedAgent() { return 0; }

    // Penerima di proses :wanna yang membuka lagi activity slot kustom
    // sesudah proses slot itu membunuh dirinya sendiri (slot dipakai
    // ulang selagi proses lama hidup). Jeda singkat memberi waktu
    // proses lama benar-benar mati, jadi proses baru memasang suffix
    // folder sesi generasi baru di Application.onCreate.
    public static class RestartReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            int slot = intent.getIntExtra("slot", -1);
            int tries = intent.getIntExtra("tries", 1);
            if (slot < 0 || slot >= CUSTOM_SLOTS) return;
            final Context app = context.getApplicationContext();
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                try {
                    Intent open = new Intent(app,
                        ACTIVITY[FIRST_CUSTOM + slot]);
                    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    open.putExtra("openAgent", FIRST_CUSTOM + slot);
                    open.putExtra("restartTries", tries);
                    app.startActivity(open);
                } catch (Throwable ignored) { }
            }, 700);
        }
    }

    // Indeks agent stabil: 0..6 bawaan, 7+slot kustom, 19 talk (slot
    // kosong = tidak ada agent di indeks itu). Kestabilan ini membuat
    // id notifikasi sistem dan PendingIntent tetap menunjuk slot yang
    // sama walau agent kustom lain ditambah/dihapus.
    static String profileOfIndex(int idx) {
        if (idx >= 0 && idx < FIRST_CUSTOM) return AGENTS[idx].profile;
        if (idx == TALK_INDEX) return TALK_AGENT.profile;
        if (idx >= FIRST_CUSTOM && idx < FIRST_CUSTOM + CUSTOM_SLOTS) {
            return "custom" + (idx - FIRST_CUSTOM);
        }
        return "";
    }
    static boolean isCustomIndex(int idx) {
        return idx >= FIRST_CUSTOM && idx < FIRST_CUSTOM + CUSTOM_SLOTS;
    }
    // ---- Config Wanna (2.11.0) ----
    // Project URL + anon key Supabase milik pengguna, diisi di
    // Pengaturan dan disimpan di files/talk-config.txt (satu baris:
    // url \t anon-key, ter-encode) supaya terbaca segar semua
    // proses, pola yang sama dengan definisi/nama agent. Bukan
    // hardcode di APK: pengguna lain memakai proyek Supabase
    // mereka sendiri. Service_role tidak pernah masuk aplikasi.
    // Nilai key tidak pernah ditulis ke log/diagnostik; di
    // Pengaturan tampil ter-mask (password field + ••••4 terakhir).
    static File talkConfigFile(Context ctx) {
        return new File(ctx.getFilesDir(), "talk-config.txt");
    }
    // {url, anonKey} atau null bila belum diisi lengkap.
    static String[] readTalkConfig(Context ctx) {
        try {
            String v = readSmallFile(talkConfigFile(ctx)).trim();
            String[] parts = v.split("\t", -1);
            if (parts.length < 2) return null;
            String url = URLDecoder.decode(parts[0], "UTF-8").trim();
            String key = URLDecoder.decode(parts[1], "UTF-8").trim();
            if (url.isEmpty() || key.isEmpty()) return null;
            return new String[]{url, key};
        } catch (Throwable e) {
            return null;
        }
    }
    static boolean writeTalkConfig(Context ctx, String url, String key) {
        try {
            if (url == null || key == null) {
                talkConfigFile(ctx).delete();
                return true;
            }
            return writeSmallFile(talkConfigFile(ctx),
                URLEncoder.encode(url, "UTF-8") + "\t"
                    + URLEncoder.encode(key, "UTF-8"));
        } catch (Throwable e) {
            return false;
        }
    }
    // URL yang benar-benar dimuat WebView agent ini. Khusus Talk:
    // config diteruskan sekali lewat fragment (#url=..&key=..);
    // fragment tidak dikirim ke server, halaman Talk menyimpannya
    // di localStorage profil talk lalu membersihkan fragment dari
    // URL. Agent lain persis URL definisinya, tanpa perubahan.
    String effectiveUrl(Agent a) {
        if (a == null || !a.isTalk()) return a == null ? "" : a.url;
        String theme = "themeStyle=" + styleIndex()
            + "&theme=" + themeIndex()
            + "&lang=" + lang();
        String avatars = talkAvatarsFragment();
        String[] cfg = readTalkConfig(this);
        if (cfg == null) return a.url + "#" + theme + avatars;
        return a.url + "#url=" + Uri.encode(cfg[0])
            + "&key=" + Uri.encode(cfg[1]) + "&" + theme + avatars;
    }
    // Autosync foto: avatar efektif tiap agent (manual menang atas
    // otomatis) sebagai data URL PNG, dipetakan nama -> data URL
    // dalam JSON base64url di fragment. Talk meng-uploadnya ke
    // bucket talk-avatars untuk anggota yang namanya cocok.
    // Drawable brand agent sebagai data URL PNG (maks 128px, avatar Talk tampil 34px)
    // untuk autosync Talk agent berbrand tanpa avatar manual.
    String brandAvatarDataUrl(Agent a) {
        try {
            Bitmap b = BitmapFactory.decodeResource(
                getResources(), agentIconRes(a));
            if (b == null) return null;
            int side = Math.max(b.getWidth(), b.getHeight());
            if (side > 128) {
                b = Bitmap.createScaledBitmap(b,
                    Math.max(1, b.getWidth() * 128 / side),
                    Math.max(1, b.getHeight() * 128 / side), true);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!b.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                return null;
            }
            return "data:image/png;base64," + Base64.encodeToString(
                out.toByteArray(), Base64.NO_WRAP);
        } catch (Throwable e) {
            return null;
        }
    }
    String talkAvatarsFragment() {
        try {
            org.json.JSONObject map = new org.json.JSONObject();
            for (int i = 0; i < MAX_AGENTS; i++) {
                Agent ag = agentAt(i);
                if (ag == null || ag.isTalk()) continue;
                File manual = avatarFile(ag.id);
                if (!manual.isFile() && !autoAvatarAllowed(ag)) {
                    // Berbrand tanpa manual: kirim drawable brand
                    // resmi, bukan auto-avatar salah lama, supaya
                    // foto Talk ikut terkoreksi.
                    purgeLockedAutoAvatar(ag);
                    String brand = brandAvatarDataUrl(ag);
                    if (brand != null) map.put(ag.name, brand);
                    continue;
                }
                File f = manual.isFile() ? manual : autoAvatarFile(ag.id);
                if (!f.isFile() || f.length() > 300000) continue;
                byte[] bytes = new byte[(int) f.length()];
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                int off = 0;
                while (off < bytes.length) {
                    int n = in.read(bytes, off, bytes.length - off);
                    if (n < 0) break;
                    off += n;
                }
                in.close();
                if (off != bytes.length) continue;
                map.put(ag.name, "data:image/png;base64,"
                    + Base64.encodeToString(bytes, Base64.NO_WRAP));
            }
            if (map.length() == 0) return "";
            String b64 = Base64.encodeToString(
                map.toString().getBytes("UTF-8"),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            return "&avatars=" + b64;
        } catch (Throwable e) {
            return "";
        }
    }

    Agent agentAt(int idx) {
        if (idx == TALK_INDEX) {
            String renamed = readAgentNames(this).get(TALK_AGENT.id);
            String note = readAgentNotes(this).get(TALK_AGENT.id);
            String email = readAgentEmails(this).get(TALK_AGENT.id);
            if (renamed == null && note == null && email == null) return TALK_AGENT;
            Agent talk = new Agent(TALK_AGENT.id,
                renamed == null ? TALK_AGENT.name : renamed,
                note == null ? "" : note,
                TALK_AGENT.url, TALK_AGENT.profile);
            talk.email = email == null ? "" : email;
            return talk;
        }
        if (idx >= 0 && idx < FIRST_CUSTOM) {
            // Grup lama (indeks 0, Space terhapus) pensiun 2.12.0:
            // indeks/proses/sesi lain tidak bergeser.
            if (idx == 0) return null;
            boolean fresh = ensureRosterMode(this);
            if (fresh && idx != 1 && idx != 4) return null;
            Agent base = AGENTS[idx];
            String name = base.name;
            String note = readAgentNotes(this).get(base.id);
            String role = note == null ? "" : note;
            String url = base.url;
            if (fresh && idx == 1) {
                name = "Muse";
            } else if (fresh && idx == 4) {
                name = "Crosswalk";
                url = "https://crosswalk.to/me";
            }
            String renamed = readAgentNames(this).get(base.id);
            if (renamed != null) name = renamed;
            String email = readAgentEmails(this).get(base.id);
            if (name.equals(base.name) && role.equals(base.role)
                    && url.equals(base.url) && email == null) {
                return base;
            }
            Agent out = new Agent(base.id, name, role, url, base.profile);
            out.email = email == null ? "" : email;
            return out;
        }
        if (!isCustomIndex(idx)) return null;
        int slot = idx - FIRST_CUSTOM;
        CustomDef def = readCustomDefs(this).get(slot);
        if (!def.present) return null;
        String customId = "custom" + slot + "-g" + def.gen;
        String note = readAgentNotes(this).get(customId);
        Agent custom = new Agent(customId, def.name,
            note == null ? "" : note,
            def.url, "custom" + slot, slot, def.gen, def.preset);
        String email = readAgentEmails(this).get(customId);
        custom.email = email == null ? "" : email;
        return custom;
    }
    // Indeks bawaan sebelum sembunyi/urutan pengguna.
    List<Integer> defaultAgentIndices() {
        List<Integer> out = new ArrayList<>();
        out.add(TALK_INDEX);
        if (ensureRosterMode(this)) {
            out.add(1);
            out.add(4);
        } else {
            for (int i = 1; i < FIRST_CUSTOM; i++) out.add(i);
        }
        List<CustomDef> defs = readCustomDefs(this);
        for (int s = 0; s < CUSTOM_SLOTS; s++) {
            if (defs.get(s).present) out.add(FIRST_CUSTOM + s);
        }
        return out;
    }
    String agentKey(int idx) {
        Agent a = agentAt(idx);
        return a == null ? null : a.id;
    }
    // Agent bawaan yang sedang disembunyikan tapi sebenarnya ada
    // di roster mode ini (buat ditampilkan lagi lewat tombol +).
    List<Integer> hiddenBuiltinIndices() {
        RosterState st = readRosterState(this);
        List<Integer> out = new ArrayList<>();
        for (int idx : defaultAgentIndices()) {
            Agent a = agentAt(idx);
            if (a != null && !a.isCustom() && st.hidden.contains(a.id)) {
                out.add(idx);
            }
        }
        return out;
    }
    List<Integer> agentIndices() {
        List<Integer> defaults = defaultAgentIndices();
        Map<String, Integer> byKey = new HashMap<>();
        List<String> defaultKeys = new ArrayList<>();
        for (int idx : defaults) {
            String k = agentKey(idx);
            if (k == null) continue;
            byKey.put(k, idx);
            defaultKeys.add(k);
        }
        RosterState st = readRosterState(this);
        List<String> visible = rosterVisibleKeys(
            defaultKeys, st.order, st.hidden);
        List<Integer> out = new ArrayList<>();
        for (String k : visible) {
            Integer idx = byKey.get(k);
            if (idx != null) out.add(idx);
        }
        // Daftar tidak boleh kosong total (file rusak / semua
        // disembunyikan dari proses lain): Talk selalu bisa balik.
        if (out.isEmpty()) out.add(TALK_INDEX);
        return out;
    }
    void saveVisibleOrder(List<Integer> indicesInOrder) {
        List<String> visibleKeys = new ArrayList<>();
        for (int idx : indicesInOrder) {
            String k = agentKey(idx);
            if (k != null) visibleKeys.add(k);
        }
        Set<String> existing = new HashSet<>();
        for (int idx : defaultAgentIndices()) {
            String k = agentKey(idx);
            if (k != null) existing.add(k);
        }
        RosterState st = readRosterState(this);
        List<String> merged = rosterMergeOrder(
            st.order, visibleKeys, existing);
        st.order.clear();
        st.order.addAll(merged);
        writeRosterState(this, st);
    }
    int customCount() {
        int n = 0;
        for (CustomDef def : readCustomDefs(this)) if (def.present) n++;
        return n;
    }
    Agent activeAgent() {
        Agent a = agentAt(active);
        if (a != null) return a;
        Agent muse = agentAt(1);
        return muse != null ? muse : AGENTS[1];
    }

    // SATU WebView per proses, persis app pembanding. Sebelumnya
    // Grup+Muse masing-masing WebView sendiri dalam proses wanna
    // yang sama (satu tersembunyi GONE) dan Space tetap gagal
    // dimuat; sekarang pindah Grup<->Muse memuat URL agent tujuan
    // di WebView yang sama.
    WebView webView;
    String loadedAgentId;
    // Definisi yang sedang dimuat WebView proses ini; dipakai untuk
    // mendeteksi edit URL / hapus / pakai-ulang slot dari proses lain.
    String loadedDefUrl;
    boolean loadedIsMuse;
    int restartTries;
    boolean restarting;
    boolean leaving;
    FrameLayout rootLayout;
    // Viewer PDF native (overlay di atas rootLayout).
    View pdfOverlay;
    PdfCanvasView pdfCanvas;
    PdfRenderer pdfRenderer;
    ParcelFileDescriptor pdfFd;
    File pdfCacheFile;
    TextView pdfZoomLabel;
    TextView pdfPageLabel;
    int pdfGen;
    // Pill persen zoom halaman web biasa (sesaat saat pinch).
    TextView webZoomPill;
    float webZoomBaseScale;
    Runnable webZoomHide;
    int webZoomPolls;
    ImageButton agentFab;
    // Geometri popup daftar agent terakhir; Pengaturan dibuka
    // persis di posisi/lebar yang sama supaya tidak lompat.
    int lastPopupX = -1, lastPopupY = -1, lastPopupW = -1, lastPopupH = -1;
    // Avatar kustom per agent (2.9.0): agent tujuan picker gambar
    // dan preview di dialog edit/rename yang sedang terbuka.
    String pendingAvatarId;
    Agent avatarPreviewAgent;
    ImageView avatarPreview;
    Button avatarRemoveBtn;
    final Map<String, Object[]> avatarCache = new HashMap<>();
    // Avatar otomatis (2.10.0): unduhan berjalan, percobaan terakhir
    // (cooldown gagal), dan generasi per agent supaya hasil unduhan
    // lama tidak menimpa kandidat yang lebih baru.
    final Set<String> autoAvatarInFlight = new HashSet<>();
    final Map<String, Long> autoAvatarAttempts = new HashMap<>();
    final Map<String, Integer> autoAvatarGen = new HashMap<>();
    SharedPreferences prefs;
    int active = 0;
    // Cache ui-prefs.txt per proses, divalidasi isi file tiap
    // baca (file beberapa byte): proses lain yang mengganti tema
    // terlihat di sini tanpa restart (SharedPreferences
    // ter-cache per proses, mtime bisa sama untuk ganti cepat).
    static String uiPrefsRaw = null;
    static int uiStyleCache = 0;
    static int uiThemeCache = 0;
    static String uiLangCache = "id";

    // Notifikasi agent (2.0.0): titik merah di tombol melayang,
    // kartu pop-out di dekat tombol, titik per baris agent, dan
    // notifikasi sistem saat app di latar. Keadaan belum-dibaca
    // disimpan sebagai file per agent (prefs multi-proses tidak
    // bisa diandalkan antar proses); sinyal antar proses lewat
    // ordered broadcast eksplisit ke activity yang foreground.
    View fabDot;
    // Luminansi latar halaman aktif (0..1000, -1 belum diketahui):
    // glyph tombol melayang menyesuaikan warna dominan halaman.
    int pageBgLum = -1;
    View popoutView;
    final Handler mainHandler = new Handler(Looper.getMainLooper());
    Runnable popoutDismiss;
    boolean isForeground;
    BroadcastReceiver notifyReceiver;
    // Unduhan (2.4.0): id DownloadManager yang dimulai proses ini,
    // penerima selesai, dan kartu pop-out progres yang diperbarui
    // di tempat (bukan dibuat ulang tiap polling).
    BroadcastReceiver downloadReceiver;
    final Map<Long, String[]> activeDownloads = new HashMap<>();
    final Set<Long> handledDownloads = new HashSet<>();
    TextView downloadPopoutSub;
    String downloadPopoutName;
    // Unduhan yang kartu pop-out-nya ditutup pengguna (tombol x):
    // tidak dimunculkan lagi, termasuk kartu selesai/gagalnya.
    final Set<String> dismissedDownloadPopouts = new HashSet<>();
    // Kartu progres yang sudah hilang sendiri (20 detik): polling
    // progres tidak memunculkannya lagi; kartu selesai tetap boleh.
    final Set<String> expiredDownloadPopouts = new HashSet<>();
    // Tab Unduhan (2026-12-08 18:31): registry semua
    // unduhan app ini (DownloadManager + blob/data MediaStore),
    // yang selesai/gagal persisten di files/downloads.txt.
    static class Dl {
        String key, name, source, mime, uri, loc, fail;
        long dmId = -1, done, total, time;
        long lastProgressAt, lastDoneSeen = -1;
        int status; // 0 jalan, 1 selesai, 2 gagal, 3 batal
        boolean cancelled;
    }
    final java.util.List<Dl> downloads = new java.util.ArrayList<>();
    boolean downloadsLoaded;
    AlertDialog downloadsDialog;
    LinearLayout downloadsListBox;
    Runnable downloadsRefresh;
    final long[] lastSignalAt = new long[MAX_AGENTS];
    final long[] lastGenericAt = new long[MAX_AGENTS];
    final int[] lastSignalHash = new int[MAX_AGENTS];
    volatile Boolean enabledCache;
    volatile long enabledCacheAt;

    // Cookie login WebView ditulis ke disk secara async oleh Chromium;
    // tanpa flush, app yang dibunuh Android (update, memori penuh, crash
    // renderer) kehilangan cookie yang baru didapat -> login lagi.
    // Flush hanya di titik lifecycle seperti app pembanding
    // (onPause), ditambah stop/destroy/sebelum installer update/
    // manual. Tidak lagi berkala atau tiap navigasi/halaman selesai:
    // pembanding tidak melakukannya dan Space-nya jalan.
    void flushCookies(String why) {
        try {
            CookieManager.getInstance().flush();
            if (prefs != null) prefs.edit()
                .putLong("lastFlush", System.currentTimeMillis())
                .putString("lastFlushWhy", why).apply();
        } catch (Throwable ignored) { }
    }
    ValueCallback<Uri[]> fileCallback;
    // Permintaan mic/kamera halaman yang menunggu jawaban izin
    // runtime Android; di-grant/deny persis request ini sesudahnya
    // supaya panggilan langsung jalan tanpa "coba lagi".
    PermissionRequest pendingMediaRequest;

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ensureRosterMode(this);
        active = fixedAgent();
        // Launcher adalah activity indeks 0 (proses wanna, sama
        // seperti sebelumnya). Fresh tidak punya agent indeks 0,
        // jadi mulai dari Muse (indeks 1, proses/sesi yang sama).
        if (active < FIRST_CUSTOM && agentAt(active) == null) active = 1;
        // Launcher (indeks 0 -> Muse): kalau Muse disembunyikan
        // dari daftar, mulai dari agent terlihat pertama supaya
        // app tidak membuka profil yang sudah dihapus pengguna.
        if (fixedAgent() == 0 && !agentIndices().contains(active)) {
            active = agentIndices().get(0);
        }
        prefs = getSharedPreferences("wanna-talk", MODE_PRIVATE | MODE_MULTI_PROCESS);
        // Buka dari launcher (activity indeks 0): kembali ke agent
        // terakhir, bukan selalu Muse. Dulu prefs "active" ditulis
        // tapi tidak pernah dibaca di sini. Tap notifikasi
        // (openAgent eksplisit) tetap menang.
        if (fixedAgent() == 0 && (getIntent() == null
                || !getIntent().hasExtra("openAgent"))) {
            int lastAgent = savedActiveAgent();
            if (lastAgent >= 0 && lastAgent < MAX_AGENTS && lastAgent != active
                    && agentAt(lastAgent) != null
                    && agentIndices().contains(lastAgent)) {
                if (profileOfIndex(lastAgent).equals(profileOfIndex(active))) {
                    active = lastAgent;
                } else {
                    try {
                        Intent i = new Intent(this, ACTIVITY[lastAgent]);
                        i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                        i.putExtra("openAgent", lastAgent);
                        startActivity(i);
                        overridePendingTransition(0, 0);
                        finish();
                        return;
                    } catch (Throwable ignored) { }
                }
            }
        }
        applyTheme();
        restartTries = getIntent() != null
            ? getIntent().getIntExtra("restartTries", 0) : 0;
        // Tap notifikasi sistem membawa agent tujuan; Grup/Muse
        // satu proses jadi active bisa digeser di dalam proses ini.
        int openAgent = getIntent() != null
            ? getIntent().getIntExtra("openAgent", -1) : -1;
        if (openAgent >= 0 && openAgent < MAX_AGENTS
                && agentAt(openAgent) != null
                && profileOfIndex(openAgent).equals(profileOfIndex(active))) {
            active = openAgent;
        }
        // Slot kustom yang definisinya sudah dihapus (mis. tap
        // notifikasi lama): kembali ke Muse, jangan tampilkan sesi
        // agent yang sudah tidak ada.
        if (isCustomIndex(active) && agentAt(active) == null) {
            leaving = true;
            Toast.makeText(this, "Agent itu sudah dihapus.",
                Toast.LENGTH_SHORT).show();
            try {
                Intent i = new Intent(this, MuseActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(i);
                overridePendingTransition(0, 0);
            } catch (Throwable ignored) { }
            finish();
            return;
        }

        // Tanpa header: halaman full screen. Satu tombol ikon melayang
        // kiri atas (bisa digeser, posisinya diingat) membuka daftar
        // agent di bawahnya; Pengaturan ada di footer popup itu.
        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(BLACK);

        // Tombol melayang: huruf B saja tanpa kotak (glyph
        // transparan dari ikon app resmi), tint hitam/putih
        // adaptif latar halaman.
        agentFab = new ImageButton(this);
        styleFabBackground();
        agentFab.setContentDescription("Daftar agent");
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(48), dp(48),
            Gravity.TOP | Gravity.START);
        fabLp.setMargins(dp(12), dp(12), dp(12), dp(12));
        agentFab.setLayoutParams(fabLp);
        makeDraggable(agentFab);
        // Posisi geseran terakhir diingat; tanpa simpanan tetap kiri atas.
        agentFab.post(() -> {
            float fx = prefs.getFloat("fabX", -1f);
            float fy = prefs.getFloat("fabY", -1f);
            if (fx >= 0 && fy >= 0) {
                int maxX = Math.max(0, getResources().getDisplayMetrics().widthPixels - dp(48));
                int maxY = Math.max(0, getResources().getDisplayMetrics().heightPixels - dp(48));
                agentFab.setX(Math.min(fx, maxX));
                agentFab.setY(Math.min(fy, maxY));
            }
            syncFabDotPosition();
            refreshFabDot();
        });
        agentFab.setOnClickListener(v -> showAgentPopup(v));
        rootLayout.addView(agentFab);

        // Titik merah belum-dibaca di pojok tombol melayang.
        fabDot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(RED);
        dotBg.setStroke(dp(2), BLACK);
        fabDot.setBackground(dotBg);
        fabDot.setVisibility(View.GONE);
        rootLayout.addView(fabDot, new FrameLayout.LayoutParams(
            dp(12), dp(12), Gravity.TOP | Gravity.START));
        createNotificationChannels();
        registerNotifyReceiver();
        registerDownloadReceiver();

        // Urutan pembanding: WebView dibuat + loadUrl dulu, baru
        // setContentView(rootLayout).
        selectAgent(active);
        setContentView(rootLayout);
        handleNotifyIntentExtras(getIntent());
    }

    // Tombol melayang bisa digeser biar tidak menutupi tombol halaman;
    // geseran kecil tetap dianggap ketukan.
    void makeDraggable(View v) {
        final float[] down = new float[4];
        final boolean[] moved = new boolean[1];
        v.setOnTouchListener((view, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = ev.getRawX(); down[1] = ev.getRawY();
                    down[2] = view.getX(); down[3] = view.getY();
                    moved[0] = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dx = ev.getRawX() - down[0], dy = ev.getRawY() - down[1];
                    if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) moved[0] = true;
                    if (moved[0]) {
                        // Dijepit di layar: tombol tidak bisa
                        // terseret hilang keluar tepi.
                        int maxX = Math.max(0, getResources()
                            .getDisplayMetrics().widthPixels - view.getWidth());
                        int maxY = Math.max(0, getResources()
                            .getDisplayMetrics().heightPixels - view.getHeight());
                        view.setX(Math.min(Math.max(0, down[2] + dx), maxX));
                        view.setY(Math.min(Math.max(0, down[3] + dy), maxY));
                        syncFabDotPosition();
                    }
                    return moved[0];
                case MotionEvent.ACTION_UP:
                    if (moved[0]) {
                        prefs.edit().putFloat("fabX", view.getX())
                            .putFloat("fabY", view.getY()).apply();
                        syncFabDotPosition();
                        return true;
                    }
                    return false;
                default:
                    return false;
            }
        });
    }

    Button barButton(String text) {
        Button b = styledButton(text, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        lp.setMargins(dp(1), 0, dp(1), 0);
        b.setLayoutParams(lp);
        return b;
    }

    WebView current() { return webView; }

    // Agent terakhir di file kecil: SharedPreferences ter-cache
    // per proses, proses launcher bisa membaca nilai basi dari
    // proses agent lain. File selalu segar (pola ui-prefs.txt).
    int savedActiveAgent() {
        try {
            String v = readSmallFile(
                new File(getFilesDir(), "last-agent.txt")).trim();
            if (!v.isEmpty()) return Integer.parseInt(v);
        } catch (Throwable ignored) { }
        return prefs != null ? prefs.getInt("active", -1) : -1;
    }
    void persistActiveAgent(int index) {
        try {
            writeSmallFile(new File(getFilesDir(), "last-agent.txt"),
                String.valueOf(index));
        } catch (Throwable ignored) { }
        persistActiveAgent(index);
    }
    void selectAgent(int index) {
        Agent target = agentAt(index);
        if (target == null) {
            Toast.makeText(this, "Agent itu sudah dihapus.",
                Toast.LENGTH_SHORT).show();
            refreshFabDot();
            return;
        }
        // Agent terakhir WAJIB kesimpan sebelum pindah proses:
        // dulu putInt cuma di jalur se-profil, pindah ke agent
        // proses lain tidak pernah kesimpan dan buka lagi selalu
        // balik Muse (2026-12-11 23:14 WIB). commit,
        // bukan apply: proses bisa dibunuh sebelum apply mendarat.
        if (prefs != null) prefs.edit().putInt("active", index).commit();
        if (!profileOfIndex(index).equals(profileOfIndex(active))) {
            Intent i = new Intent(this, ACTIVITY[index]);
            // Persis pembanding: hanya REORDER_TO_FRONT, activity
            // standard yang sudah ada dibawa ke depan (onNewIntent),
            // tidak dibuat instance kedua.
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            i.putExtra("openAgent", index);
            try {
                startActivity(i);
                overridePendingTransition(0, 0);
            } catch (Throwable e) {
                Toast.makeText(this, "Agent " + target.name
                    + " gagal dibuka, coba lagi.", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        active = index;
        String effUrl = effectiveUrl(target);
        refreshFabAvatar();
        clearUnread(target.id);
        Agent a = target;
        // Slot dipakai ulang selagi proses generasi lama masih hidup:
        // folder sesi proses ini masih milik agent lama, jadi mulai
        // ulang proses supaya suffix generasi baru terpasang dan
        // agent baru benar-benar mulai dari login kosong.
        if (a.isCustom() && processCustomGen != a.gen && !restarting) {
            restartCustomProcess(a);
            return;
        }
        if (webView == null) {
            webView = createWebView(a);
            // WebView anak pertama rootLayout (di bawah tombol
            // melayang), MATCH_PARENT persis pembanding.
            rootLayout.addView(webView, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            loadedAgentId = a.id;
            loadedDefUrl = effUrl;
            loadedIsMuse = a.isMuse();
            webView.loadUrl(effUrl);
        } else if (!a.id.equals(loadedAgentId)
                || !effUrl.equals(loadedDefUrl)) {
            // Grup<->Muse satu proses/satu WebView: muat URL tujuan
            // di WebView yang sama, bukan WebView kedua tersembunyi.
            // URL kustom yang baru diedit juga dimuat di sini. Bila
            // edit berpindah dari/ke Muse, konfigurasi WebView harus
            // berganti (persis pembanding vs popup OAuth), jadi
            // WebView diganti satu-satunya WebView proses ini.
            if (a.isMuse() != loadedIsMuse) {
                try {
                    rootLayout.removeView(webView);
                    webView.destroy();
                } catch (Throwable ignored) { }
                webView = createWebView(a);
                rootLayout.addView(webView, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            }
            loadedAgentId = a.id;
            loadedDefUrl = effUrl;
            loadedIsMuse = a.isMuse();
            webView.loadUrl(effUrl);
        }
        syncNav();
        bringFabFront();
    }

    // Mulai ulang proses slot kustom ini: penerima di proses :wanna
    // membuka lagi activity-nya sesudah proses ini mati. Sesudah 3x
    // gagal, jatuh ke pembersihan sesi di tempat (cookie/storage/
    // cache dibuang) supaya tetap bisa login kosong.
    void restartCustomProcess(Agent a) {
        if (restartTries >= 3) {
            wipeSessionAndLoad(a);
            return;
        }
        restarting = true;
        Toast.makeText(this, "Menyiapkan sesi kosong untuk " + a.name + "…",
            Toast.LENGTH_SHORT).show();
        flushCookies("sebelum-restart-slot");
        try {
            Intent restart = new Intent(this, RestartReceiver.class);
            restart.setAction(ACTION_RESTART_CUSTOM);
            restart.putExtra("slot", a.slot);
            restart.putExtra("tries", restartTries + 1);
            sendBroadcast(restart);
        } catch (Throwable e) {
            restarting = false;
            wipeSessionAndLoad(a);
            return;
        }
        mainHandler.postDelayed(
            () -> android.os.Process.killProcess(android.os.Process.myPid()),
            300);
    }
    void wipeSessionAndLoad(Agent a) {
        restarting = false;
        if (webView == null) {
            webView = createWebView(a);
            rootLayout.addView(webView, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        }
        loadedAgentId = a.id;
        loadedDefUrl = a.url;
        loadedIsMuse = a.isMuse();
        try { WebStorage.getInstance().deleteAllData(); }
        catch (Throwable ignored) { }
        try {
            webView.clearCache(true);
            webView.clearHistory();
            webView.clearFormData();
            webView.clearSslPreferences();
            webView.clearMatches();
        } catch (Throwable ignored) { }
        try {
            CookieManager.getInstance().removeAllCookies(
                ok -> webView.loadUrl(a.url));
        } catch (Throwable e) {
            webView.loadUrl(a.url);
        }
        bringFabFront();
    }

    int indexOf(Agent a) {
        for (int i : agentIndices()) {
            Agent other = agentAt(i);
            if (other != null && other.id.equals(a.id)) return i;
        }
        return active;
    }
    void bringFabFront() {
        if (agentFab != null) agentFab.bringToFront();
        if (fabDot != null && fabDot.getVisibility() == View.VISIBLE) {
            fabDot.bringToFront();
        }
        if (popoutView != null) popoutView.bringToFront();
    }

    // Diagnostik error web terakhir untuk Pengaturan: hanya jenis,
    // host, dan kode — tanpa path/query yang bisa berisi token.
    void recordWebError(Agent a, String type, String url, int code) {
        try {
            String host = url == null ? "-" : Uri.parse(url).getHost();
            if (host == null) host = "-";
            prefs.edit().putString("lastWebError",
                new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                    .format(new java.util.Date())
                + " " + a.name + " " + type + " " + host + " kode " + code).apply();
        } catch (Throwable ignored) { }
    }
    String webErrorDiagnostic() {
        String e = prefs != null ? prefs.getString("lastWebError", null) : null;
        return tr("Error web: ", "Web error: ")
            + (e == null ? tr("tidak ada", "none") : e);
    }

    // Pengaturan WebView: disamakan dengan app multi-account Muse
    // yang terbukti bisa membuka Space di MatePad (dibedah
    // read-only dari APK-nya): HANYA JavaScript + DOM storage +
    // database yang dinyalakan, sisanya dibiarkan default WebView.
    // Versi kita sebelumnya mengubah banyak hal sekaligus (UA dibuang
    // token "; wv"/"Version/4.0"-nya, wide viewport + overview,
    // mixed-content compatibility, hardware layer, offscreen
    // pre-raster, service-worker client, multiple windows di tab
    // Muse) dan Space tetap "Couldn't load this space" / blank,
    // jadi 1.8.0 kembali ke pola minimal itu. Pengecualian yang
    // dipertahankan: cookie pihak ketiga diterima (iframe Space
    // lintas origin), file:// ditolak, dan popup login hanya untuk
    // agent non-Muse (Claude/ChatGPT/Crosswalk/Gemini) yang memang
    // butuh jendela OAuth; tab Muse tanpa multiple windows persis
    // seperti app pembanding.

    // Enter di keyboard layar = baris baru, bukan kirim.
    // Hanya editable multiline yang di-intercept: textarea,
    // atau contenteditable dengan aria-multiline="true" / tinggi
    // lebih dari satu baris (composer chat). Input satu baris
    // (login, search, email, password) tidak disentuh, Enter tetap
    // submit seperti biasa. Shift+Enter dan Enter saat IME composing
    // juga dibiarkan native. Tombol kirim di layar tidak diubah.

    // Clipboard (2.13.11): navigator.clipboard.writeText di WebView
    // Android ditolak (tidak ada izin clipboard untuk halaman),
    // jadi tombol Salin/salin-link di halaman agent gagal diam-diam.
    // Override writeText/write + execCommand('copy') diarahkan ke
    // bridge native WannaClipboard yang menulis ke clipboard sistem.
    // Hanya tulis, tidak ada baca clipboard. Bridge native sendiri
    // hanya menerima dari host agent itu / Talk lokal, jadi halaman
    // luar yang kebetulan terbuka tidak bisa menimpa clipboard.
    static final String CLIPBOARD_JS =
        "(function(){"
        + "if(window.__wannaClipboardInstalled)return;"
        + "window.__wannaClipboardInstalled=true;"
        + "var B=window.WannaClipboard;"
        + "if(!B||!B.copyText)return;"
        + "function writeText(t){"
        + "try{return B.copyText(String(t==null?'':t))"
        + "?Promise.resolve():Promise.reject(new Error('copy failed'));"
        + "}catch(e){return Promise.reject(e);}}"
        + "function write(items){"
        + "try{var list=Array.prototype.slice.call(items||[]);"
        + "for(var i=0;i<list.length;i++){var it=list[i];"
        + "if(it&&it.types&&it.types.indexOf('text/plain')>=0){"
        + "return it.getType('text/plain').then(function(b){return b.text();})"
        + ".then(writeText);}}"
        + "return Promise.reject(new Error('no text/plain'));"
        + "}catch(e){return Promise.reject(e);}}"
        + "try{"
        + "if(navigator.clipboard){"
        + "try{navigator.clipboard.writeText=writeText;}catch(e){}"
        + "try{navigator.clipboard.write=write;}catch(e){}"
        + "}else{"
        + "Object.defineProperty(navigator,'clipboard',"
        + "{value:{writeText:writeText,write:write},configurable:true});"
        + "}}catch(e){}"
        + "try{var orig=document.execCommand.bind(document);"
        + "document.execCommand=function(cmd){"
        + "if(cmd&&String(cmd).toLowerCase()==='copy'){"
        + "var sel='';try{sel=String(window.getSelection()||'');}catch(e){}"
        + "if(sel){try{if(B.copyText(sel))return true;}catch(e){}}"
        + "}"
        + "return orig.apply(null,arguments);};"
        + "}catch(e){}"
        + "})();";

    // Klik download di chat Muse tidak memicu DownloadListener
    // (blob/fetch di halaman), jadi klik ditangkap di sini dan
    // isinya dialirkan ke bridge unduhan (2026-12-10).
    static final String DOWNLOAD_CLICK_JS =
        "(function(){"
        + "if(window.__wannaDlClick)return;"
        + "window.__wannaDlClick=true;"
        + "async function send(url,name){"
        + "var id='dl'+Date.now()+'-'+Math.floor(Math.random()*1e6);var started=false;"
        + "try{var r=await fetch(url);"
        + "if(!r.ok)throw new Error('http '+r.status);"
        + "var buf=new Uint8Array(await r.arrayBuffer());"
        + "var mime=(r.headers.get('content-type')||'')"
        + ".split(';')[0];"
        + "if(/\\.apk$/i.test(name||''))"
        + "mime='application/vnd.android.package-archive';"
        + "if(/\\.pdf$/i.test(name||''))"
        + "mime='application/pdf';"
        + "WannaDownload.start(id,name||'unduhan',mime,"
        + "buf.length,location.hostname,1);started=true;"
        + "var CH=65536;"
        + "for(var i=0;i<buf.length;i+=CH){"
        + "var bin='';var part=buf.subarray(i,i+CH);"
        + "for(var j=0;j<part.length;j+=8192){"
        + "bin+=String.fromCharCode.apply(null,"
        + "part.subarray(j,j+8192));}"
        + "WannaDownload.chunk(id,btoa(bin));"
        + "await new Promise(function(res){setTimeout(res,0);});}"
        + "WannaDownload.done(id);"
        + "}catch(e){try{if(started)"
        + "WannaDownload.error(id,String(e));else "
        + "WannaDownload.failed(name||'unduhan',String(e),"
        + "location.hostname);}catch(_){}}}"
        + "function findName(scope){try{"
        + "var t=(scope&&scope.textContent)||'';"
        + "var m=t.match(/[\\w.\\-() ]+\\."
        + "(apk|pdf|zip|png|jpe?g|mp4|mp3|docx?|xlsx?|pptx?|txt)\\b/i);"
        + "return m?m[0].trim():'';}catch(e){return '';}}"
        // Panel preview PDF Muse: tombol unduh tidak punya
        // link blob di DOM; sesudah klik, halaman bikin anchor
        // blob lepas-DOM lalu .click(), atau window.open(blob).
        // Klik dokumen tidak pernah kena, unduhan jatuh ke
        // viewer cache dan file tidak tersimpan
        // (laporan 2026-12-11 23:10). Tandai niat unduh + cegat dua
        // jalur lepas-DOM itu.
        + "var intentAt=0;"
        + "function markIntent(){intentAt=Date.now();"
        + "try{WannaDownload.markDownloadIntent();}catch(_){}}"
        + "try{var origAClick=HTMLAnchorElement.prototype.click;"
        + "HTMLAnchorElement.prototype.click=function(){"
        + "try{var href=this.href||'';"
        + "var dl=this.getAttribute"
        + "?this.getAttribute('download'):null;"
        + "if(href&&dl!==null&&dl!==undefined){"
        + "markIntent();send(href,dl||findName(document)"
        + "||'unduhan');return;}"
        + "if(href.indexOf('blob:')===0"
        + "&&Date.now()-intentAt<15000){"
        + "send(href,findName(document)||'unduhan.pdf');"
        + "return;}}catch(_){}"
        + "return origAClick.apply(this,arguments);};}catch(_){}"
        + "try{var origOpen=window.open;"
        + "window.open=function(u){"
        + "try{if(u&&String(u).indexOf('blob:')===0"
        + "&&Date.now()-intentAt<15000){"
        + "send(String(u),findName(document)||'unduhan.pdf');"
        + "return null;}}catch(_){}"
        + "return origOpen.apply(window,arguments);};}catch(_){}"
        + "document.addEventListener('click',function(e){"
        + "var t=e.target;if(!t||!t.closest)return;"
        + "var a=t.closest('a[download],a[href^=\"blob:\"]');"
        + "if(a){e.preventDefault();e.stopPropagation();"
        + "markIntent();"
        + "send(a.href,a.getAttribute('download')"
        + "||findName(a.closest('div,section,article,li')"
        + "||document)||'unduhan');"
        + "return;}"
        + "var b=t.closest('button,[role=\"button\"]');"
        + "if(!b)return;"
        + "var label=((b.getAttribute('aria-label')||'')+' '"
        + "+(b.textContent||'')).toLowerCase();"
        + "if(label.indexOf('download')<0"
        + "&&label.indexOf('unduh')<0)return;"
        + "markIntent();"
        + "var scope=b.closest('div,section,article,li')"
        + "||document;"
        + "var link=scope.querySelector("
        + "'a[download],a[href^=\"blob:\"]')"
        + "||document.querySelector('a[href^=\"blob:\"]');"
        + "if(link){e.preventDefault();e.stopPropagation();"
        + "send(link.href,link.getAttribute('download')"
        + "||findName(scope)||'unduhan');}"
        + "},true);"
        + "})();";

    // Preview PDF/file Muse hidup di dalam halaman muse.ai,
    // bukan viewer native. Zoom bawaan WebView di host itu
    // dimatikan supaya cubit/pan milik canvas Space, akibatnya
    // pinch di preview PDF mati total dan pill mentok 100%
    // (video 2026-12-11 00:54). Watcher ini mendeteksi
    // panel preview PDF kebuka, lalu native menyalakan zoom
    // WebView hanya selama panel itu ada; panel tutup, zoom
    // mati lagi dan canvas Space aman. Sinyal: embed/object/
    // iframe PDF besar, nama .pdf (teks/title/aria) di header
    // atas, atau >=2 canvas/img halaman besar bertumpuk
    // (canvas Space cuma satu, jadi tidak ikut kena).
    static final String PDF_PREVIEW_ZOOM_JS =
        "(function(){"
        + "if(window.__wannaPdfZoomWatch)return;"
        + "window.__wannaPdfZoomWatch=true;"
        + "var last=-1;"
        + "function vis(r){return r.width>0&&r.height>0"
        + "&&r.bottom>0&&r.right>0"
        + "&&r.top<innerHeight&&r.left<innerWidth;}"
        + "function detect(){try{"
        + "var els=document.querySelectorAll("
        + "'embed,object,iframe');"
        + "for(var i=0;i<els.length;i++){var e=els[i];"
        + "var r=e.getBoundingClientRect();"
        + "if(!vis(r)||r.width<innerWidth*0.4"
        + "||r.height<innerHeight*0.3)continue;"
        + "var s=((e.getAttribute('type')||'')+' '"
        + "+(e.getAttribute('src')||'')+' '"
        + "+(e.getAttribute('data')||'')).toLowerCase();"
        + "if(s.indexOf('pdf')>=0"
        + "||s.indexOf('blob:')>=0)return 1;}"
        + "var heads=document.querySelectorAll("
        + "'div,span,h1,h2,p,a');"
        + "for(var j=0;j<heads.length;j++){var h=heads[j];"
        + "var hr=h.getBoundingClientRect();"
        + "if(!vis(hr)||hr.top>140||hr.height>64"
        + "||hr.width<60)continue;"
        + "var t=((h.getAttribute('title')||'')+' '"
        + "+(h.getAttribute('aria-label')||'')+' '"
        + "+(h.childElementCount===0"
        + "?(h.textContent||''):''));"
        + "if(/\\.pdf(\\s|$|\\?)/i.test(t)"
        + "&&t.length<200)return 1;}"
        + "var pages=document.querySelectorAll('canvas,img');"
        + "var big=0;"
        + "for(var k=0;k<pages.length;k++){"
        + "var pr=pages[k].getBoundingClientRect();"
        + "if(vis(pr)&&pr.width>innerWidth*0.5"
        + "&&pr.height>innerHeight*0.35)big++;}"
        + "if(big>=2)return 1;"
        + "}catch(_){}"
        + "return 0;}"
        + "function scan(){var v=detect();"
        + "if(v!==last){last=v;"
        + "try{WannaNotify.pdfPreview(v);}catch(_){}}}"
        + "scan();"
        + "setInterval(scan,700);"
        + "try{new MutationObserver(function(){"
        + "clearTimeout(window.__wannaPdfZoomT);"
        + "window.__wannaPdfZoomT=setTimeout(scan,250);"
        + "}).observe(document.documentElement,"
        + "{childList:true,subtree:true});}catch(_){}"
        + "})();";

    static final String ENTER_NEWLINE_JS =
        "(function(){"
        + "if(window.__wannaEnterNewline)return;"
        + "window.__wannaEnterNewline=true;"
        + "function multiline(el){"
        + "if(!el||!el.tagName)return false;"
        + "var tag=el.tagName.toLowerCase();"
        + "if(tag==='textarea')return true;"
        + "if(!el.isContentEditable)return false;"
        + "if(el.getAttribute('aria-multiline')==='true')return true;"
        + "var lh=parseFloat(getComputedStyle(el).lineHeight)||20;"
        + "return el.offsetHeight>lh*1.6;"
        + "}"
        + "function insertNewline(el){"
        + "try{if(document.execCommand('insertText',false,'\\n'))return;}catch(e){}"
        + "if(typeof el.selectionStart==='number'&&el.setRangeText){"
        + "el.setRangeText('\\n',el.selectionStart,el.selectionEnd,'end');"
        + "el.dispatchEvent(new Event('input',{bubbles:true}));}"
        + "}"
        + "document.addEventListener('keydown',function(e){"
        + "if(e.key!=='Enter'||e.shiftKey||e.ctrlKey||e.metaKey||e.altKey)return;"
        + "if(e.isComposing)return;"
        + "if(!multiline(e.target))return;"
        + "e.preventDefault();e.stopPropagation();"
        + "insertNewline(e.target);"
        + "},true);"
        + "})();";


    // ---- Notifikasi agent (2.0.0) ----
    // JS di bawah disuntik di onPageFinished (pola yang sama dengan
    // ENTER_NEWLINE_JS), hanya di host agent itu sendiri. Isinya:
    // override Notification API + serviceWorker.showNotification
    // (judul/isi hanya yang situs sendiri berikan), observer badge
    // angka "(n)" di judul tab (hanya angkanya), dan sinyal generik
    // aria-live/role status-alert-log (hanya panjang+hash lokal di
    // JS; teksnya tidak pernah dikirim ke native). Bukan web push:
    // agent yang prosesnya mati / belum pernah dibuka tidak bisa
    // memberi sinyal apa pun.
    static final String NOTIFY_JS =
        "(function(){\n"
        + "if(window.__wannaNotifyInstalled){\n"
        + "  try{if(window.__wannaNotifyRescan)window.__wannaNotifyRescan();}catch(e){}\n"
        + "  return;\n"
        + "}\n"
        + "window.__wannaNotifyInstalled=true;\n"
        + "var B=window.WannaNotify;\n"
        + "if(!B)return;\n"
        + "function enabled(){try{return !!B.isEnabled();}catch(e){return false;}}\n"
        + "function post(t,b,k){\n"
        + "  try{B.post(String(t==null?'':t),String(b==null?'':b),k||'notification');}catch(e){}\n"
        + "}\n"
        + "// 1) Notification API: situs yang memanggil new Notification(...) /\n"
        + "// requestPermission diarahkan ke bridge. Judul/isi hanya yang situs\n"
        + "// sendiri berikan ke API itu; tidak ada scraping isi halaman.\n"
        + "try{\n"
        + "  function WannaNotification(title,options){\n"
        + "    options=options||{};\n"
        + "    if(enabled())post(title,options.body||'','notification');\n"
        + "    this.title=String(title==null?'':title);\n"
        + "    this.body=String(options.body||'');\n"
        + "    this.tag=String(options.tag||'');\n"
        + "    this.onclick=null;this.onclose=null;this.onerror=null;this.onshow=null;\n"
        + "  }\n"
        + "  WannaNotification.prototype.close=function(){\n"
        + "    if(this.onclose){try{this.onclose();}catch(e){}}\n"
        + "  };\n"
        + "  WannaNotification.prototype.addEventListener=function(){};\n"
        + "  WannaNotification.prototype.removeEventListener=function(){};\n"
        + "  WannaNotification.prototype.dispatchEvent=function(){return true;};\n"
        + "  try{\n"
        + "    Object.defineProperty(WannaNotification,'permission',{\n"
        + "      get:function(){return enabled()?'granted':'denied';}\n"
        + "    });\n"
        + "  }catch(e){WannaNotification.permission='granted';}\n"
        + "  WannaNotification.requestPermission=function(cb){\n"
        + "    var p=enabled()?'granted':'denied';\n"
        + "    if(typeof cb==='function'){try{cb(p);}catch(e){}}\n"
        + "    return Promise.resolve(p);\n"
        + "  };\n"
        + "  WannaNotification.maxActions=0;\n"
        + "  window.Notification=WannaNotification;\n"
        + "}catch(e){}\n"
        + "// 2) Service worker: registration.showNotification(...) diarahkan ke\n"
        + "// bridge; getNotifications selalu kosong (WebView memang tidak punya\n"
        + "// notifikasi SW asli yang bisa didaftar). Ini BUKAN web push: tanpa\n"
        + "// halaman/proses hidup tidak ada yang sampai.\n"
        + "try{\n"
        + "  if(navigator.serviceWorker){\n"
        + "    var wrapReg=function(reg){\n"
        + "      if(!reg)return reg;\n"
        + "      try{\n"
        + "        reg.showNotification=function(title,options){\n"
        + "          options=options||{};\n"
        + "          if(enabled())post(title,options.body||'','service-worker');\n"
        + "          return Promise.resolve();\n"
        + "        };\n"
        + "      }catch(e){}\n"
        + "      try{\n"
        + "        reg.getNotifications=function(){return Promise.resolve([]);};\n"
        + "      }catch(e){}\n"
        + "      return reg;\n"
        + "    };\n"
        + "    try{\n"
        + "      if(navigator.serviceWorker.ready&&navigator.serviceWorker.ready.then){\n"
        + "        navigator.serviceWorker.ready.then(wrapReg).catch(function(){});\n"
        + "      }\n"
        + "    }catch(e){}\n"
        + "    try{\n"
        + "      var origRegister=navigator.serviceWorker.register;\n"
        + "      if(origRegister){\n"
        + "        var boundRegister=origRegister.bind(navigator.serviceWorker);\n"
        + "        navigator.serviceWorker.register=function(){\n"
        + "          return boundRegister.apply(null,arguments).then(wrapReg);\n"
        + "        };\n"
        + "      }\n"
        + "    }catch(e){}\n"
        + "    try{\n"
        + "      if(window.ServiceWorkerRegistration&&ServiceWorkerRegistration.prototype){\n"
        + "        var proto=ServiceWorkerRegistration.prototype;\n"
        + "        if(!proto.__wannaWrapped){\n"
        + "          try{proto.__wannaWrapped=true;}catch(e){}\n"
        + "          try{\n"
        + "            proto.showNotification=function(title,options){\n"
        + "              options=options||{};\n"
        + "              if(enabled())post(title,options.body||'','service-worker');\n"
        + "              return Promise.resolve();\n"
        + "            };\n"
        + "          }catch(e){}\n"
        + "          try{\n"
        + "            proto.getNotifications=function(){return Promise.resolve([]);};\n"
        + "          }catch(e){}\n"
        + "        }\n"
        + "      }\n"
        + "    }catch(e){}\n"
        + "  }\n"
        + "}catch(e){}\n"
        + "// 3) Badge angka di judul tab: \"(3) ...\" Hanya angkanya yang dikirim\n"
        + "// ke native, bukan teks judulnya.\n"
        + "var lastTitle=document.title||'';\n"
        + "function titleCountOf(t){\n"
        + "  var m=/\\((\\d+)\\)/.exec(t||'');\n"
        + "  return m?parseInt(m[1],10):0;\n"
        + "}\n"
        + "function checkTitle(){\n"
        + "  var t=document.title||'';\n"
        + "  if(t===lastTitle)return;\n"
        + "  lastTitle=t;\n"
        + "  try{B.titleCount(titleCountOf(t));}catch(e){}\n"
        + "}\n"
        + "try{B.titleCount(titleCountOf(lastTitle));}catch(e){}\n"
        + "try{\n"
        + "  var titleEl=document.querySelector('title');\n"
        + "  if(titleEl){\n"
        + "    new MutationObserver(checkTitle).observe(titleEl,{\n"
        + "      childList:true,characterData:true,subtree:true\n"
        + "    });\n"
        + "  }\n"
        + "}catch(e){}\n"
        + "setInterval(checkTitle,3000);\n"
        + "// 4) Sinyal generik aria-live / role status-alert-log: hanya panjang\n"
        + "// + hash lokal yang dibandingkan di JS untuk tahu teks berubah dan\n"
        + "// sudah tenang (streaming selesai); yang dikirim ke native cuma\n"
        + "// sinyal generik tanpa teks apa pun.\n"
        + "function hashOf(s){\n"
        + "  var h=0;\n"
        + "  for(var i=0;i<s.length;i++){h=((h<<5)-h+s.charCodeAt(i))|0;}\n"
        + "  return h;\n"
        + "}\n"
        + "function snapshot(el){\n"
        + "  var txt=(el.textContent||'').replace(/\\s+/g,' ').trim();\n"
        + "  var tail=txt.length>5000?txt.slice(-5000):txt;\n"
        + "  return {len:txt.length,key:hashOf(tail)+':'+txt.length};\n"
        + "}\n"
        + "function watchLive(el){\n"
        + "  if(!el||el.__wannaLive)return;\n"
        + "  try{el.__wannaLive=true;}catch(e){return;}\n"
        + "  var settled=snapshot(el);\n"
        + "  var timer=null;\n"
        + "  try{\n"
        + "    new MutationObserver(function(){\n"
        + "      if(timer)clearTimeout(timer);\n"
        + "      timer=setTimeout(function(){\n"
        + "        var now=snapshot(el);\n"
        + "        if(now.len>=4&&now.key!==settled.key\n"
        + "            &&Math.abs(now.len-settled.len)>=12&&enabled()){\n"
        + "          try{B.generic('live-region');}catch(e){}\n"
        + "        }\n"
        + "        settled=now;\n"
        + "      },2500);\n"
        + "    }).observe(el,{childList:true,characterData:true,subtree:true});\n"
        + "  }catch(e){}\n"
        + "}\n"
        + "function scanLive(){\n"
        + "  try{\n"
        + "    var els=document.querySelectorAll(\n"
        + "      '[aria-live=\"polite\"],[aria-live=\"assertive\"],'\n"
        + "      +'[role=\"status\"],[role=\"alert\"],[role=\"log\"]');\n"
        + "    for(var i=0;i<els.length;i++)watchLive(els[i]);\n"
        + "  }catch(e){}\n"
        + "}\n"
        + "window.__wannaNotifyRescan=scanLive;\n"
        + "scanLive();\n"
        + "setInterval(scanLive,8000);\n"
        + "})();";



    // Luminansi latar di pojok kiri atas halaman (di bawah tombol
    // melayang): elemen di titik itu dinaiki sampai ketemu latar
    // tidak transparan; fallback body/html/theme-color. Hanya
    // angka luminansi yang dikirim ke native, berkala + saat
    // class/style html-body berubah (toggle tema SPA).
    static final String PAGE_BG_JS =
        "(function(){\n"
        + "if(window.__wannaBgInstalled){try{window.__wannaBgScan();}catch(e){}return;}\n"
        + "window.__wannaBgInstalled=true;\n"
        + "var B=window.WannaNotify;if(!B||!B.pageBg)return;\n"
        + "function lum(r,g,b){return Math.round((0.2126*r+0.7152*g+0.0722*b)/255*1000);}\n"
        + "function parse(c){var m=/rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)(?:,\\s*([\\d.]+))?\\)/.exec(c||'');"
        + "if(!m)return -1;if(m[4]!==undefined&&parseFloat(m[4])<0.5)return -1;"
        + "return lum(+m[1],+m[2],+m[3]);}\n"
        + "function scan(){try{\n"
        + "var el=document.elementFromPoint(24,24);var v=-1;\n"
        + "while(el&&v<0){v=parse(getComputedStyle(el).backgroundColor);el=el.parentElement;}\n"
        + "if(v<0&&document.body)v=parse(getComputedStyle(document.body).backgroundColor);\n"
        + "if(v<0)v=parse(getComputedStyle(document.documentElement).backgroundColor);\n"
        + "if(v>=0)B.pageBg(v);\n"
        + "}catch(e){}}\n"
        + "window.__wannaBgScan=scan;scan();\n"
        + "setInterval(scan,3000);\n"
        + "try{new MutationObserver(function(){scan();}).observe(document.documentElement,"
        + "{attributes:true,attributeFilter:['class','style','data-theme']});}catch(e){}\n"
        + "})();";

    // ---- Avatar otomatis per agent (2.10.0) ----
    // JS disuntik di onPageFinished hanya di host agent itu sendiri
    // (guard notifyHostAllowed yang sama dengan NOTIFY_JS). Isinya
    // hanya mencari SATU gambar avatar dari halaman agent itu:
    // 1) img/elemen avatar-profil di DOM (Muse: img avatar agent;
    //    generik: foto profil di header/nav/sidebar, bulat, kotak),
    // 2) og:image/twitter:image, 3) apple-touch-icon/favicon png.
    // Yang dikirim ke native hanya URL gambar itu (+ jenisnya)
    // lewat bridge WannaNotify yang sudah ada; tidak ada teks
    // halaman, tidak ada cookie yang dibaca JS. SPA yang baru
    // me-render avatar sesudah load ditangkap scan ulang terjadwal
    // + MutationObserver ter-throttle (berhenti sesudah 2 menit).
    // blob: kecil diubah jadi data URL; data URL raksasa ditolak.
    static final String AUTO_AVATAR_JS =
        "(function(){\n"
        + "if(window.__wannaAvatarInstalled){\n"
        + "  try{if(window.__wannaAvatarScan)window.__wannaAvatarScan();}catch(e){}\n"
        + "  return;\n"
        + "}\n"
        + "window.__wannaAvatarInstalled=true;\n"
        + "var B=window.WannaNotify;\n"
        + "if(!B||!B.avatar)return;\n"
        + "var lastSent='';\n"
        + "function abs(u){try{return new URL(u,location.href).href;}catch(e){return '';}}\n"
        + "function badExt(u){\n"
        + "  var p=u.split('?')[0].split('#')[0].toLowerCase();\n"
        + "  return p.slice(-4)==='.svg'||p.slice(-4)==='.ico'\n"
        + "    ||u.indexOf('data:image/svg')===0;\n"
        + "}\n"
        + "function srcOf(img){\n"
        + "  var best='',bestW=0;\n"
        + "  var ss=img.getAttribute('srcset')||'';\n"
        + "  if(ss){\n"
        + "    var parts=ss.split(',');\n"
        + "    for(var i=0;i<parts.length;i++){\n"
        + "      var p=parts[i].trim().split(/\\s+/);\n"
        + "      if(!p[0])continue;\n"
        + "      var w=0,m;\n"
        + "      if(p[1]&&(m=/^(\\d+)w$/.exec(p[1])))w=parseInt(m[1],10);\n"
        + "      else if(p[1]&&(m=/^([\\d.]+)x$/.exec(p[1])))w=parseFloat(m[1])*100;\n"
        + "      if(w>=bestW&&w<=1024){best=p[0];bestW=w;}\n"
        + "    }\n"
        + "  }\n"
        + "  return abs(best||img.currentSrc||img.src||'');\n"
        + "}\n"
        + "function hintOf(el){\n"
        + "  var h='';\n"
        + "  try{\n"
        + "    h=(el.getAttribute('alt')||'')+' '\n"
        + "      +(el.getAttribute('aria-label')||'')+' '\n"
        + "      +(el.getAttribute('data-testid')||'')+' '\n"
        + "      +(el.getAttribute('title')||'')+' '+(el.id||'')+' ';\n"
        + "    var c=el.className;\n"
        + "    h+=(c&&c.baseVal!==undefined?c.baseVal:(c||''));\n"
        + "  }catch(e){}\n"
        + "  return h.toLowerCase();\n"
        + "}\n"
        + "function send(url,kind){\n"
        + "  if(!url||badExt(url))return false;\n"
        + "  if(url===lastSent)return true;\n"
        + "  if(url.indexOf('data:')===0&&url.length>900000)return false;\n"
        + "  lastSent=url;\n"
        + "  if(url.indexOf('blob:')===0){\n"
        + "    try{\n"
        + "      fetch(url).then(function(r){return r.blob();})\n"
        + "      .then(function(b){\n"
        + "        if(!b||b.size>524288||b.type.indexOf('image/')!==0)return;\n"
        + "        var fr=new FileReader();\n"
        + "        fr.onload=function(){\n"
        + "          var d=String(fr.result||'');\n"
        + "          if(d&&d!==lastSent&&!badExt(d)){\n"
        + "            lastSent=d;\n"
        + "            try{B.avatar(d,kind);}catch(e){}\n"
        + "          }\n"
        + "        };\n"
        + "        fr.readAsDataURL(b);\n"
        + "      }).catch(function(){});\n"
        + "    }catch(e){}\n"
        + "    return true;\n"
        + "  }\n"
        + "  try{B.avatar(url,kind);}catch(e){}\n"
        + "  return true;\n"
        + "}\n"
        + "function scanDom(){\n"
        + "  var best='',bestScore=80;\n"
        + "  var imgs=document.querySelectorAll('img');\n"
        + "  for(var i=0;i<imgs.length;i++){\n"
        + "    var img=imgs[i];\n"
        + "    var r=img.getBoundingClientRect();\n"
        + "    var w=r.width,h=r.height;\n"
        + "    if(w<18||h<18||w>220||h>220)continue;\n"
        + "    var ratio=w/h;\n"
        + "    if(ratio<0.6||ratio>1.67)continue;\n"
        + "    var cs=getComputedStyle(img);\n"
        + "    if(cs.display==='none'||cs.visibility==='hidden'\n"
        + "        ||parseFloat(cs.opacity||'1')<0.1)continue;\n"
        + "    var url=srcOf(img);\n"
        + "    if(!url||badExt(url))continue;\n"
        + "    var hint=hintOf(img);\n"
        + "    var score=0,inChrome=false,inList=false;\n"
        + "    var el=img.parentElement,depth=0;\n"
        + "    while(el&&depth<5){\n"
        + "      var tag=(el.tagName||'').toLowerCase();\n"
        + "      var role=(el.getAttribute&&el.getAttribute('role'))||'';\n"
        + "      if(tag==='header'||tag==='nav'||tag==='aside'\n"
        + "          ||role==='banner'||role==='navigation'\n"
        + "          ||role==='complementary')inChrome=true;\n"
        + "      if(tag==='main'||tag==='article'||tag==='li')inList=true;\n"
        + "      if(depth<3)hint+=' '+hintOf(el);\n"
        + "      el=el.parentElement;depth++;\n"
        + "    }\n"
        + "    if(/clock|history|schedule|calendar|settings|gear|search|menu|home|star|heart|bell|chevron|arrow|play|pause|mic|camera|send|attach|logo|sprite|emoji|sticker|badge|favicon/.test(hint))continue;\n"
        + "    if(!/avatar|profile|profil|user[-_ ]?pic|account[-_ ]?pic|account|akun/.test(hint))continue;\n"
        + "    if(/avatar/.test(hint))score+=70;\n"
        + "    else if(/profile|profil|user[-_ ]?pic|account[-_ ]?pic/.test(hint))score+=55;\n"
        + "    if(inChrome)score+=25;\n"
        + "    if(inList&&!/avatar/.test(hint))score-=25;\n"
        + "    var rad=cs.borderRadius||'';\n"
        + "    if(rad.indexOf('50%')>=0||/rounded-full/.test(hint))score+=20;\n"
        + "    else if(parseFloat(rad)>=w/2-1)score+=20;\n"
        + "    if(w>=24&&w<=96)score+=15;\n"
        + "    if(r.top<140)score+=10;\n"
        + "    if(r.left<320)score+=8;\n"
        + "    if(r.bottom>window.innerHeight-140&&r.left<320)score+=15;\n"
        + "    if(img.complete&&img.naturalWidth>=64)score+=10;\n"
        + "    else if(img.complete&&img.naturalWidth>0&&img.naturalWidth<24)score-=20;\n"
        + "    if(score>bestScore){bestScore=score;best=url;}\n"
        + "  }\n"
        + "  if(best)return best;\n"
        + "  var els=document.querySelectorAll(\n"
        + "    '[class*=\"avatar\" i],[class*=\"profile\" i],'\n"
        + "    +'[data-testid*=\"avatar\" i]');\n"
        + "  for(var j=0;j<els.length;j++){\n"
        + "    var e2=els[j];\n"
        + "    if((e2.tagName||'').toLowerCase()==='img')continue;\n"
        + "    var r2=e2.getBoundingClientRect();\n"
        + "    if(r2.width<18||r2.height<18||r2.width>220||r2.height>220)continue;\n"
        + "    var bg=getComputedStyle(e2).backgroundImage||'';\n"
        + "    var mm=/url\\([\"']?([^\"')]+)[\"']?\\)/.exec(bg);\n"
        + "    if(!mm)continue;\n"
        + "    if(/clock|history|schedule|calendar|settings|gear|logo|icon/.test(hintOf(e2)))continue;\n"
        + "    var u2=abs(mm[1]);\n"
        + "    if(u2&&!badExt(u2))return u2;\n"
        + "  }\n"
        + "  return '';\n"
        + "}\n"
        + "function scanMeta(){\n"
        + "  var sels=['meta[property=\"og:image\"]',\n"
        + "    'meta[property=\"og:image:url\"]',\n"
        + "    'meta[name=\"twitter:image\"]'];\n"
        + "  for(var i=0;i<sels.length;i++){\n"
        + "    var m=document.querySelector(sels[i]);\n"
        + "    var c=m&&(m.getAttribute('content')||'');\n"
        + "    if(c){var u=abs(c);if(u&&!badExt(u))return u;}\n"
        + "  }\n"
        + "  return '';\n"
        + "}\n"
        + "function scanIcon(){\n"
        + "  var links=document.querySelectorAll('link[rel]');\n"
        + "  var best='',bestScore=-1;\n"
        + "  for(var i=0;i<links.length;i++){\n"
        + "    var rel=(links[i].getAttribute('rel')||'').toLowerCase();\n"
        + "    if(rel.indexOf('icon')<0)continue;\n"
        + "    var href=links[i].getAttribute('href')||'';\n"
        + "    if(!href)continue;\n"
        + "    var u=abs(href);\n"
        + "    if(!u||badExt(u))continue;\n"
        + "    var score=0;\n"
        + "    if(rel.indexOf('apple-touch-icon')>=0)score+=30;\n"
        + "    if(u.split('?')[0].toLowerCase().slice(-4)==='.png')score+=20;\n"
        + "    var sizes=links[i].getAttribute('sizes')||'';\n"
        + "    var sm=/(\\d+)x\\d+/.exec(sizes);\n"
        + "    if(sm)score+=Math.min(30,parseInt(sm[1],10)/8);\n"
        + "    if(score>bestScore){bestScore=score;best=u;}\n"
        + "  }\n"
        + "  if(best)return best;\n"
        + "  return abs('/apple-touch-icon.png');\n"
        + "}\n"
        + "function scan(){\n"
        + "  try{\n"
        + "    var d=scanDom();\n"
        + "    if(d&&send(d,'dom'))return;\n"
        + "    var m=scanMeta();\n"
        + "    if(m&&send(m,'og'))return;\n"
        + "    var ic=scanIcon();\n"
        + "    if(ic)send(ic,'icon');\n"
        + "  }catch(e){}\n"
        + "}\n"
        + "window.__wannaAvatarScan=scan;\n"
        + "scan();\n"
        + "setTimeout(scan,900);\n"
        + "setTimeout(scan,2500);\n"
        + "setTimeout(scan,6000);\n"
        + "setTimeout(scan,15000);\n"
        + "try{\n"
        + "  var lastScan=Date.now(),pending=false;\n"
        + "  var stopAt=Date.now()+120000;\n"
        + "  var obs=new MutationObserver(function(){\n"
        + "    var now=Date.now();\n"
        + "    if(now>stopAt){obs.disconnect();return;}\n"
        + "    if(pending)return;\n"
        + "    pending=true;\n"
        + "    var wait=Math.max(0,3000-(now-lastScan))+400;\n"
        + "    setTimeout(function(){\n"
        + "      pending=false;lastScan=Date.now();scan();\n"
        + "    },wait);\n"
        + "  });\n"
        + "  obs.observe(document.documentElement,{\n"
        + "    childList:true,subtree:true,attributes:true,\n"
        + "    attributeFilter:['src','srcset','class','style']});\n"
        + "}catch(e){}\n"
        + "})();";


    // Bridge JS -> native, hanya di WebView utama (popup login OAuth
    // tidak dipasangi). Sinyal dari host di luar domain agent aktif
    // diabaikan, jadi halaman lain yang kebetulan terbuka tidak bisa
    // memicu notifikasi agent.

    // Bridge clipboard native: hanya menulis teks yang halaman
    // agent sendiri minta salin (tombol Salin / salin link).
    // Dibatasi host agent pemilik WebView ini atau Talk lokal;
    // halaman luar tidak bisa menimpa clipboard pengguna.
    public final class ClipboardBridge {
        final Agent agent;
        final WebView view;
        ClipboardBridge(Agent a, WebView v) { agent = a; view = v; }
        @JavascriptInterface public boolean copyText(String text) {
            try {
                if (text == null || text.isEmpty()
                        || text.length() > 100000) return false;
                String url = view != null ? view.getUrl() : null;
                boolean talkLocal = url != null
                    && url.startsWith("file:///android_asset/talk");
                if (!talkLocal && !notifyHostAllowed(
                        agentIndexById(agent.id), url)) return false;
                android.content.ClipboardManager cm =
                    (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
                if (cm == null) return false;
                cm.setPrimaryClip(android.content.ClipData
                    .newPlainText("Wanna", text));
                return true;
            } catch (Throwable e) {
                return false;
            }
        }
    }

    public final class NotifyBridge {
        @JavascriptInterface public boolean isEnabled() {
            return notifyEnabled();
        }
        @JavascriptInterface public void post(String title, String body,
                String kind) {
            runOnUiThread(() -> {
                int idx = loadedAgentIndex();
                String url = webView != null ? webView.getUrl() : null;
                // Talk lokal (file:///android_asset/talk) tidak
                // punya host; tanpa pengecualian ini badge judul
                // Talk tidak pernah sampai native.
                boolean talkLocal = url != null
                    && url.startsWith("file:///android_asset/talk");
                if (talkLocal || notifyHostAllowed(idx, url)) {
                    onNotifySignal(idx, title, body, kind);
                }
            });
        }
        @JavascriptInterface public void generic(String kind) {
            post("", "", kind);
        }
        // Avatar otomatis: halaman agent sendiri melaporkan URL
        // satu gambar avatarnya; native memvalidasi host halaman,
        // jenis, dan URL gambarnya sebelum mengunduh apa pun.
        @JavascriptInterface public void avatar(String url, String kind) {
            runOnUiThread(() -> {
                int idx = loadedAgentIndex();
                if (notifyHostAllowed(idx,
                        webView != null ? webView.getUrl() : null)) {
                    onAutoAvatarFound(idx, url, kind);
                }
            });
        }
        // Warna dominan halaman di bawah tombol melayang: hanya
        // angka luminansi, tidak ada isi halaman yang dikirim.
        @JavascriptInterface public void pageBg(int lumMilli) {
            runOnUiThread(() -> {
                int v = Math.max(0, Math.min(1000, lumMilli));
                if (Math.abs(v - pageBgLum) > 60) {
                    pageBgLum = v;
                    refreshFabAvatar();
                }
            });
        }
        // Panel preview PDF Muse kebuka/tutup (watcher
        // PDF_PREVIEW_ZOOM_JS): zoom bawaan WebView dinyalakan
        // hanya selama panel ada, supaya pinch PDF jalan tapi
        // canvas Space tetap pegang cubitnya sendiri. Hanya
        // host muse.ai, halaman lain tidak bisa mengubah ini.
        @JavascriptInterface public void pdfPreview(int on) {
            runOnUiThread(() -> {
                if (webView == null) return;
                String url = webView.getUrl();
                if (url == null || !url.contains("muse.ai")) return;
                boolean zoom = on != 0;
                webView.getSettings().setSupportZoom(zoom);
                webView.getSettings()
                    .setBuiltInZoomControls(zoom);
                webView.getSettings()
                    .setDisplayZoomControls(false);
                if (zoom) {
                    // Basis persen pill dihitung ulang dari
                    // skala panel yang baru kebuka.
                    webZoomBaseScale = 0;
                    captureWebZoomBase(webView);
                }
            });
        }
        @JavascriptInterface public void titleCount(int n) {
            runOnUiThread(() -> {
                int idx = loadedAgentIndex();
                String url = webView != null ? webView.getUrl() : null;
                boolean talkLocal = url != null
                    && url.startsWith("file:///android_asset/talk");
                if (talkLocal || notifyHostAllowed(idx, url)) {
                    handleTitleCount(idx, n);
                }
            });
        }
    }

    int loadedAgentIndex() {
        // -1 bila agent yang dimuat sudah dihapus / slotnya dipakai
        // ulang: sinyal dari halaman lama tidak boleh menempel ke
        // agent baru di slot yang sama.
        if (loadedAgentId == null) return -1;
        for (int i : agentIndices()) {
            Agent a = agentAt(i);
            if (a != null && a.id.equals(loadedAgentId)) return i;
        }
        return -1;
    }
    int agentIndexById(String id) {
        if (id == null) return -1;
        for (int i : agentIndices()) {
            Agent a = agentAt(i);
            if (a != null && a.id.equals(id)) return i;
        }
        return -1;
    }

    // Sinyal hanya diterima dari host layanan agent itu sendiri
    // (bawaan maupun kustom): host URL agent + subdomainnya, plus
    // alias yang dikenal (ChatGPT juga di chat.openai.com).
    boolean notifyHostAllowed(int idx, String url) {
        Agent a = agentAt(idx);
        if (a == null || url == null) return false;
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.US);
            if (host.startsWith("www.")) host = host.substring(4);
            List<String> domains = new ArrayList<>();
            String base = hostOf(a.url);
            if (base != null) {
                domains.add(base.startsWith("www.") ? base.substring(4) : base);
            }
            String preset = a.isCustom() ? a.preset
                : presetKeyForUrl(a.url);
            if ("chatgpt".equals(preset)) {
                domains.add("chatgpt.com");
                domains.add("chat.openai.com");
            } else if ("muse".equals(preset)) {
                domains.add("muse.ai");
            } else if ("claude".equals(preset)) {
                domains.add("claude.ai");
            } else if ("gemini".equals(preset)) {
                domains.add("gemini.google.com");
            } else if ("whatsapp".equals(preset)) {
                domains.add("web.whatsapp.com");
            } else if ("perplexity".equals(preset)) {
                domains.add("perplexity.ai");
            } else if ("grok".equals(preset)) {
                domains.add("grok.com");
            }
            if (a.profile.equals("crosswalk")) domains.add("crosswalk.to");
            for (String d : domains) {
                if (host.equals(d) || host.endsWith("." + d)) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    // Keadaan notifikasi antar proses disimpan sebagai file kecil di
    // files/notify (satu folder app yang sama untuk semua proses):
    // enabled.txt, unread-<agent>, titlecount-<agent>, perm-asked.
    // Tulis lewat file sementara + rename supaya proses lain tidak
    // membaca file setengah jadi.
    File notifyDir() {
        File d = new File(getFilesDir(), "notify");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    String readNotifyFile(String name) {
        File f = new File(notifyDir(), name);
        if (!f.isFile()) return null;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            return br.readLine();
        } catch (Throwable e) {
            return null;
        }
    }
    void writeNotifyFile(String name, String content) {
        try {
            File tmp = new File(notifyDir(), name + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(content.getBytes("UTF-8"));
            }
            File dest = new File(notifyDir(), name);
            if (!tmp.renameTo(dest)) {
                try (FileOutputStream fos = new FileOutputStream(dest)) {
                    fos.write(content.getBytes("UTF-8"));
                }
                tmp.delete();
            }
        } catch (Throwable ignored) { }
    }

    boolean notifyEnabled() {
        long now = System.currentTimeMillis();
        Boolean cached = enabledCache;
        if (cached != null && now - enabledCacheAt < 2000) return cached;
        String v = readNotifyFile("enabled.txt");
        boolean on = v == null || !"0".equals(v.trim());
        enabledCache = on;
        enabledCacheAt = now;
        return on;
    }
    void setNotifyEnabled(boolean on) {
        writeNotifyFile("enabled.txt", on ? "1" : "0");
        enabledCache = on;
        enabledCacheAt = System.currentTimeMillis();
    }
    // On/off per jenis: talk / agent / download / update, file
    // kecil antar proses sama seperti enabled.txt. Default nyala.
    boolean notifyKindEnabled(String kind) {
        if (!notifyEnabled()) return false;
        String v = readNotifyFile("kind-" + kind + ".txt");
        return v == null || !"0".equals(v.trim());
    }
    void setNotifyKindEnabled(String kind, boolean on) {
        writeNotifyFile("kind-" + kind + ".txt", on ? "1" : "0");
        if (!on) cancelKindNotifications(kind);
    }
    void cancelKindNotifications(String kind) {
        try {
            NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            if ("talk".equals(kind)) {
                nm.cancel(100 + TALK_INDEX);
            } else if ("agent".equals(kind)) {
                for (int i : agentIndices())
                    if (i != TALK_INDEX) nm.cancel(100 + i);
                nm.cancel(NOTIFY_ID_AGENT_SUMMARY);
            } else if ("download".equals(kind)) {
                for (int id : notifiedDownloadIds) nm.cancel(id);
                notifiedDownloadIds.clear();
                notifiedDownloadLines.clear();
                nm.cancel(NOTIFY_ID_DOWNLOAD_SUMMARY);
            } else if ("update".equals(kind)) {
                nm.cancel(NOTIFY_ID_UPDATE);
            }
        } catch (Throwable ignored) { }
    }
    final java.util.Set<Integer> notifiedDownloadIds =
        new java.util.HashSet<>();
    final java.util.List<String> notifiedDownloadLines =
        new java.util.ArrayList<>();

    // Link eksternal: setting default buka link host lain di
    // browser bawaan (Chrome); host agent + login tetap di app.
    boolean openLinksExternal() {
        return prefs != null && prefs.getBoolean("open_links_external", false);
    }
    boolean isAuthHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase().replaceFirst("^www\\.", "");
        return h.equals("accounts.google.com")
            || h.equals("login.microsoftonline.com")
            || h.equals("login.live.com") || h.equals("appleid.apple.com")
            || h.equals("github.com") || h.equals("auth.openai.com")
            || h.startsWith("accounts.") || h.startsWith("login.")
            || h.startsWith("auth.") || h.contains(".auth0.com");
    }
    boolean shouldOpenExternal(Agent a, Uri url) {
        if (!openLinksExternal() || a == null || a.isTalk() || url == null) return false;
        String scheme = url.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) return false;
        String host = url.getHost();
        if (host == null || isAuthHost(host)) return false;
        String agentHost = Uri.parse(effectiveUrl(a)).getHost();
        if (agentHost == null) return false;
        String h = host.toLowerCase().replaceFirst("^www\\.", "");
        String ah = agentHost.toLowerCase().replaceFirst("^www\\.", "");
        return !h.equals(ah) && !h.endsWith("." + ah);
    }
    void openExternalUrl(Uri url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, url)); }
        catch (Exception ignored) { }
    }

    boolean hasUnread(String id) {
        return new File(notifyDir(), "unread-" + id).exists();
    }
    void setUnread(String id, boolean unread) {
        if (unread) {
            writeNotifyFile("unread-" + id,
                String.valueOf(System.currentTimeMillis()));
        } else {
            try { new File(notifyDir(), "unread-" + id).delete(); }
            catch (Throwable ignored) { }
        }
    }
    // Mengunjungi agent membersihkan titiknya + notifikasi sistemnya.
    void clearUnread(String id) {
        if (hasUnread(id)) setUnread(id, false);
        int idx = agentIndexById(id);
        if (idx >= 0) cancelSystemNotification(idx);
        refreshFabDot();
    }
    void clearAllUnread() {
        for (int i : agentIndices()) {
            Agent a = agentAt(i);
            if (a == null) continue;
            writeAgentNote(this, a.id, null);
        setUnread(a.id, false);
            cancelSystemNotification(i);
        }
        refreshFabDot();
    }
    int storedTitleCount(String id) {
        String v = readNotifyFile("titlecount-" + id);
        if (v == null) return 0;
        try { return Integer.parseInt(v.trim()); }
        catch (Throwable e) { return 0; }
    }
    void handleTitleCount(int idx, int n) {
        Agent a = agentAt(idx);
        if (a == null || n < 0) return;
        int stored = storedTitleCount(a.id);
        // Selalu simpan angka terbaru (termasuk saat toggle mati /
        // agent sedang dilihat) supaya kenaikan berikutnya yang
        // memicu sinyal, bukan angka lama yang sama.
        writeNotifyFile("titlecount-" + a.id, String.valueOf(n));
        if (n > stored && n > 0) {
            onNotifySignal(idx, "",
                idx == TALK_INDEX
                    ? tr("Ada " + n + " pesan baru di Wanna.",
                        n + " new messages in Wanna.")
                    : tr("Ada " + n + " belum dibaca di " + a.name + ".",
                        n + " unread in " + a.name + "."),
                "title");
        }
    }

    static String truncate(String v, int max) {
        if (v == null) return "";
        String t = v.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }

    // Satu pintu semua sinyal. Agent yang sedang dilihat di foreground
    // tidak dapat titik/pop-out. Selain itu: tandai belum-dibaca,
    // lalu ordered broadcast; activity foreground (proses mana pun)
    // menampilkan pop-out dan menandai hasil 1. Kalau tidak ada yang
    // foreground, hasil tetap 0 dan proses pengirim memasang
    // notifikasi sistem.
    void onNotifySignal(int idx, String title, String body, String kind) {
        Agent a = agentAt(idx);
        if (a == null || !notifyEnabled()) return;
        if (!notifyKindEnabled(idx == TALK_INDEX ? "talk" : "agent"))
            return;
        // Talk punya badge judul yang presisi; sinyal generik
        // aria-live timeline/typing cuma bikin dobel.
        if (idx == TALK_INDEX && "live-region".equals(kind)) return;
        String t = truncate(title, 120);
        String b = truncate(body, 240);
        String k = kind == null ? "notification" : kind;
        long now = System.currentTimeMillis();
        boolean generic = "live-region".equals(k);
        int hash = (k + "|" + t + "|" + b).hashCode();
        if (generic && now - lastGenericAt[idx] < 45000) return;
        if (!generic && hash == lastSignalHash[idx]
                && now - lastSignalAt[idx] < 60000) return;
        if (isForeground && idx == active) {
            clearUnread(a.id);
            return;
        }
        lastSignalAt[idx] = now;
        lastSignalHash[idx] = hash;
        if (generic) lastGenericAt[idx] = now;
        setUnread(a.id, true);
        refreshFabDot();
        Intent intent = new Intent(ACTION_NOTIFY);
        intent.setPackage(getPackageName());
        intent.putExtra("agent", idx);
        intent.putExtra("agentId", a.id);
        intent.putExtra("title", t);
        intent.putExtra("body", b);
        try {
            sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    if (getResultCode() != 1) {
                        postSystemNotification(idx, t, b);
                    }
                }
            }, mainHandler, 0, null, null);
        } catch (Throwable e) {
            postSystemNotification(idx, t, b);
        }
    }

    void registerNotifyReceiver() {
        notifyReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (!isForeground) return;
                int idx = intent.getIntExtra("agent", -1);
                Agent a = agentAt(idx);
                // Agent sudah dihapus / slot dipakai ulang sesudah
                // sinyal dikirim: abaikan, jangan tempel ke agent baru.
                if (a == null
                        || !a.id.equals(intent.getStringExtra("agentId"))) {
                    return;
                }
                setResultCode(1);
                abortBroadcast();
                if (idx == active) {
                    clearUnread(a.id);
                    return;
                }
                refreshFabDot();
                showPopout(idx, intent.getStringExtra("title"),
                    intent.getStringExtra("body"));
            }
        };
        IntentFilter filter = new IntentFilter(ACTION_NOTIFY);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(notifyReceiver, filter,
                    Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(notifyReceiver, filter);
            }
        } catch (Throwable ignored) { }
    }

    void syncFabDotPosition() {
        if (fabDot == null || agentFab == null) return;
        fabDot.setX(agentFab.getX() + dp(38));
        fabDot.setY(agentFab.getY() - dp(2));
    }
    void refreshFabDot() {
        if (fabDot == null) return;
        boolean any = false;
        for (int i : agentIndices()) {
            Agent a = agentAt(i);
            if (a != null && hasUnread(a.id)) { any = true; break; }
        }
        fabDot.setVisibility(any ? View.VISIBLE : View.GONE);
        syncFabDotPosition();
        if (any) fabDot.bringToFront();
    }

    String popoutText(int idx, String title, String body) {
        String t = title == null ? "" : title.trim();
        String b = body == null ? "" : body.trim();
        if (t.isEmpty() && b.isEmpty()) {
            return "Ada aktivitas baru. Ketuk untuk membuka.";
        }
        if (b.isEmpty()) return t;
        Agent a = agentAt(idx);
        if (t.isEmpty() || (a != null && t.equals(a.name))) return b;
        return t + " \u2014 " + b;
    }

    void dismissPopout() {
        downloadPopoutSub = null;
        downloadPopoutName = null;
        if (popoutDismiss != null) mainHandler.removeCallbacks(popoutDismiss);
        popoutDismiss = null;
        if (popoutView != null) {
            rootLayout.removeView(popoutView);
            popoutView = null;
        }
    }

    // Kartu pop-out di dekat tombol melayang, hilang sendiri 4 detik,
    // ketuk untuk langsung pindah ke agent itu. Titik merah tetap
    // tinggal sampai agentnya benar-benar dikunjungi.
    void showPopout(int idx, String title, String body) {
        Agent a = agentAt(idx);
        if (a == null) return;
        showCardPopout(a.name, popoutText(idx, title, body),
            () -> selectAgent(idx), 4000, R.drawable.ic_action_bell, a);
    }
    // Kartu pop-out generik dekat tombol melayang. dismissMs 0 =
    // tetap tampil sampai diganti/diketuk (progres unduhan).
    void showCardPopout(String headText, String bodyText,
            Runnable click, long dismissMs) {
        showCardPopout(headText, bodyText, click, dismissMs,
            R.drawable.ic_action_bell);
    }
    void showCardPopout(String headText, String bodyText,
            Runnable click, long dismissMs, int iconRes) {
        showCardPopout(headText, bodyText, click, dismissMs, iconRes, null);
    }
    void showCardPopout(String headText, String bodyText,
            Runnable click, long dismissMs, int iconRes, Agent agent) {
        dismissPopout();
        downloadPopoutSub = null;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(panelDrawable());
        applyGlassBlur(card);
        card.setElevation(styleIndex() == 0 ? dp(4) : dp(10));
        clipRounded(card, radiusPanelDp());
        // Garis aksen kiri seperti preview.
        View accentBar = new View(this);
        accentBar.setBackgroundColor(accentInk());
        card.addView(accentBar, new LinearLayout.LayoutParams(
            dp(3), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        inner.setPadding(dp(12), dp(10), dp(14), dp(10));
        // Ubin ikon netral: avatar agent / ikon merek tampil apa
        // adanya, ikon aksi (lonceng/unduhan) diwarnai aksen.
        FrameLayout tile = new FrameLayout(this);
        Bitmap av = agent == null ? null : avatarBitmap(agent);
        if (av != null) {
            tile.setBackground(tileDrawable(false));
            clipRounded(tile, radiusTileDp());
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(av);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
            tile.addView(iv);
        } else {
            int res = agent == null ? iconRes : agentIconRes(agent);
            if (agent == null && !isBrandIcon(res)) {
                tile.setBackground(tileDrawable(false));
                clipRounded(tile, radiusTileDp());
                ImageView iv = iconView(res, accentInk(), 24);
                iv.setLayoutParams(new FrameLayout.LayoutParams(
                    dp(24), dp(24), Gravity.CENTER));
                tile.addView(iv);
            } else {
                fillIconTile(tile, res, false);
            }
        }
        inner.addView(tile, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, 0, 0);
        TextView name = new TextView(this);
        name.setText(headText);
        name.setTextColor(WHITE);
        styleText(name, 15, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView sub = new TextView(this);
        sub.setText(bodyText);
        sub.setMaxLines(3);
        downloadPopoutSub = sub;
        sub.setTextColor(GREY);
        styleText(sub, 13, false);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, dp(3), 0, 0);
        texts.addView(sub);
        inner.addView(texts, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // Tombol tutup: kartu hilang dan (untuk unduhan) tidak
        // dimunculkan lagi oleh polling/selesai.
        // Ikon silang universal (RP-57), target sentuh 44dp
        // penuh (glyph teks lama cuma 32dp lebar).
        FrameLayout closeBtn = new FrameLayout(this);
        closeBtn.setContentDescription("Tutup notifikasi");
        closeBtn.setClickable(true);
        closeBtn.setFocusable(true);
        ImageView closeIcon = iconView(
            R.drawable.ic_action_close, GREY, 24);
        closeIcon.setLayoutParams(new FrameLayout.LayoutParams(
            dp(24), dp(24), Gravity.CENTER));
        closeBtn.addView(closeIcon);
        closeBtn.setOnClickListener(v -> {
            if (downloadPopoutName != null) {
                dismissedDownloadPopouts.add(downloadPopoutName);
            }
            dismissPopout();
        });
        inner.addView(closeBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        card.addView(inner, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        int screenWdp = (int) (getResources().getDisplayMetrics().widthPixels
            / getResources().getDisplayMetrics().density);
        int width = Math.min(dp(screenWdp >= 840 ? 420
                : screenWdp >= 600 ? 400 : 340),
            getResources().getDisplayMetrics().widthPixels - dp(24));
        rootLayout.addView(card, new FrameLayout.LayoutParams(width,
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        popoutView = card;
        card.setOnClickListener(v -> {
            // Ketuk kartu unduhan = selesai dengan kartu ini;
            // polling tidak boleh memunculkannya lagi.
            if (downloadPopoutName != null) {
                dismissedDownloadPopouts.add(downloadPopoutName);
            }
            dismissPopout();
            if (click != null) click.run();
        });
        card.post(() -> {
            if (popoutView != card) return;
            int screenW = getResources().getDisplayMetrics().widthPixels;
            int screenH = getResources().getDisplayMetrics().heightPixels;
            float x = Math.min(Math.max(dp(8), agentFab.getX()),
                Math.max(dp(8), screenW - width - dp(8)));
            float y = agentFab.getY() + dp(56);
            if (y + card.getHeight() > screenH - dp(12)) {
                y = agentFab.getY() - card.getHeight() - dp(8);
            }
            if (y < dp(8)) y = dp(8);
            card.setX(x);
            card.setY(y);
        });
        card.bringToFront();
        if (fabDot != null && fabDot.getVisibility() == View.VISIBLE) {
            fabDot.bringToFront();
        }
        if (dismissMs > 0) {
            popoutDismiss = () -> {
                if (downloadPopoutName != null) {
                    expiredDownloadPopouts.add(downloadPopoutName);
                }
                dismissPopout();
            };
            mainHandler.postDelayed(popoutDismiss, dismissMs);
        }
    }

    void createNotificationChannels() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel talk = new NotificationChannel(
                NOTIFY_CHANNEL_TALK,
                tr("Pesan Wanna", "Wanna messages"),
                NotificationManager.IMPORTANCE_DEFAULT);
            talk.setDescription(tr("Pesan baru di ruang Wanna",
                "New messages in the Wanna room"));
            talk.enableLights(true);
            talk.setLightColor(RED);
            talk.enableVibration(true);
            talk.setShowBadge(true);
            nm.createNotificationChannel(talk);
            NotificationChannel agent = new NotificationChannel(
                NOTIFY_CHANNEL,
                tr("Notifikasi agent", "Agent notifications"),
                NotificationManager.IMPORTANCE_DEFAULT);
            agent.setDescription(tr("Aktivitas baru dari agent",
                "New activity from your agents"));
            agent.enableLights(true);
            agent.setLightColor(RED);
            agent.setShowBadge(true);
            nm.createNotificationChannel(agent);
            NotificationChannel dl = new NotificationChannel(
                NOTIFY_CHANNEL_DOWNLOAD,
                tr("Unduhan", "Downloads"),
                NotificationManager.IMPORTANCE_LOW);
            dl.setDescription(tr("Unduhan selesai atau gagal",
                "Downloads finished or failed"));
            dl.setShowBadge(false);
            nm.createNotificationChannel(dl);
            NotificationChannel up = new NotificationChannel(
                NOTIFY_CHANNEL_UPDATE,
                tr("Update aplikasi", "App updates"),
                NotificationManager.IMPORTANCE_LOW);
            up.setDescription(tr("Versi baru Wanna tersedia",
                "A new Wanna version is available"));
            up.setShowBadge(false);
            nm.createNotificationChannel(up);
        } catch (Throwable ignored) { }
    }
    boolean notificationPermissionGranted() {
        return Build.VERSION.SDK_INT < 33
            || checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && !notificationPermissionGranted()) {
            try {
                requestPermissions(
                    new String[]{"android.permission.POST_NOTIFICATIONS"},
                    NOTIF_PERM);
            } catch (Throwable ignored) { }
        }
    }
    // Sekali saja saat pertama dibuka sesudah update, supaya
    // notifikasi latar langsung bisa jalan; sesudah itu hanya dari
    // Pengaturan.
    void maybeRequestNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33 || !notifyEnabled()
                || notificationPermissionGranted()) return;
        if (new File(notifyDir(), "perm-asked").exists()) return;
        writeNotifyFile("perm-asked", "1");
        requestNotificationPermission();
    }
    NotificationManager notifyManager() {
        try {
            NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
            if (nm == null || !nm.areNotificationsEnabled()
                    || !notificationPermissionGranted()) return null;
            createNotificationChannels();
            return nm;
        } catch (Throwable e) { return null; }
    }
    PendingIntent openAgentPendingIntent(int idx, int req) {
        Intent open = new Intent(this, ACTIVITY[idx]);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
            | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        open.putExtra("openAgent", idx);
        return PendingIntent.getActivity(this, req, open,
            PendingIntent.FLAG_UPDATE_CURRENT
                | PendingIntent.FLAG_IMMUTABLE);
    }
    void cancelSystemNotification(int idx) {
        try {
            NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(100 + idx);
                refreshAgentSummary(nm);
            }
        } catch (Throwable ignored) { }
    }
    // Ringkasan grup agent: hanya tampil kalau 2+ agent belum
    // dibaca, isinya daftar nama agent (anti-spam: satu baris
    // ringkasan, bukan tumpukan bunyi).
    void refreshAgentSummary(NotificationManager nm) {
        try {
            java.util.List<String> names = new java.util.ArrayList<>();
            for (int i : agentIndices()) {
                if (i == TALK_INDEX) continue;
                Agent a = agentAt(i);
                if (a != null && hasUnread(a.id)) names.add(a.name);
            }
            if (names.size() < 2) {
                nm.cancel(NOTIFY_ID_AGENT_SUMMARY);
                return;
            }
            Notification.InboxStyle inbox =
                new Notification.InboxStyle()
                .setBigContentTitle(tr(
                    names.size() + " agent ada aktivitas baru",
                    names.size() + " agents have new activity"));
            for (String n : names) inbox.addLine(n);
            Notification summary = new Notification.Builder(
                    this, NOTIFY_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(tr("Aktivitas agent",
                    "Agent activity"))
                .setContentText(tr(
                    names.size() + " agent belum dibaca",
                    names.size() + " agents unread"))
                .setStyle(inbox)
                .setGroup(NOTIFY_GROUP_AGENT)
                .setGroupSummary(true)
                .setGroupAlertBehavior(
                    Notification.GROUP_ALERT_CHILDREN)
                .setColor(RED)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .build();
            nm.notify(NOTIFY_ID_AGENT_SUMMARY, summary);
        } catch (Throwable ignored) { }
    }
    void postSystemNotification(int idx, String title, String body) {
        Agent a = agentAt(idx);
        boolean talk = idx == TALK_INDEX;
        if (a == null || !notifyKindEnabled(talk ? "talk" : "agent"))
            return;
        NotificationManager nm = notifyManager();
        if (nm == null) return;
        try {
            PendingIntent pi = openAgentPendingIntent(idx, idx);
            String text = popoutText(idx, title, body);
            String head = talk ? "Wanna" : a.name;
            Notification.Builder nb = new Notification.Builder(this,
                    talk ? NOTIFY_CHANNEL_TALK : NOTIFY_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(head)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle()
                    .bigText(text).setBigContentTitle(head))
                .setSubText(talk ? tr("Ruang agent", "Agent room")
                    : "Wanna")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setGroup(talk ? NOTIFY_GROUP_TALK
                    : NOTIFY_GROUP_AGENT)
                .setGroupAlertBehavior(
                    Notification.GROUP_ALERT_CHILDREN)
                .setColor(RED)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(new Notification.Builder(this,
                        talk ? NOTIFY_CHANNEL_TALK : NOTIFY_CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(head)
                    .setContentText(tr("Ada aktivitas baru.",
                        "New activity."))
                    .build())
                .addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        this, R.drawable.ic_action_forward),
                    talk ? tr("Buka Talk", "Open Talk")
                        : tr("Buka", "Open"), pi).build());
            int count = storedTitleCount(a.id);
            if (count > 0) nb.setNumber(count);
            Bitmap av = avatarBitmap(a);
            if (av != null) nb.setLargeIcon(av);
            nm.notify(100 + idx, nb.build());
            if (!talk) refreshAgentSummary(nm);
        } catch (Throwable ignored) { }
    }
    // Tes dari Pengaturan: contoh persis bentuk notifikasi Talk,
    // berlabel tes, tidak menandai apa pun belum-dibaca.
    void postTestNotification() {
        if (!notificationPermissionGranted()) {
            requestNotificationPermission();
            return;
        }
        NotificationManager nm = notifyManager();
        if (nm == null) return;
        try {
            PendingIntent pi =
                openAgentPendingIntent(TALK_INDEX, 777);
            String text = tr(
                "Begini tampilan notifikasi pesan Talk. "
                    + "Ketuk untuk membuka Talk.",
                "This is how a Talk message notification looks. "
                    + "Tap to open Talk.");
            Notification n = new Notification.Builder(this,
                    NOTIFY_CHANNEL_TALK)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Wanna")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle()
                    .bigText(text).setBigContentTitle("Wanna"))
                .setSubText(tr("Tes notifikasi",
                    "Notification test"))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setColor(RED)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        this, R.drawable.ic_action_forward),
                    tr("Buka Talk", "Open Talk"), pi).build())
                .build();
            nm.notify(100 + TALK_INDEX, n);
        } catch (Throwable ignored) { }
    }
    // Unduhan selesai/gagal saat app di latar (di depan, kartu
    // pop-out yang bicara). Ketuk = buka file; aksi kedua =
    // daftar Unduhan di app. Grup + ringkasan anti-spam.
    void postDownloadNotification(Dl d) {
        if (d == null || isForeground
                || !notifyKindEnabled("download")) return;
        // PDF blob dibuka di viewer, bukan unduhan tersimpan.
        if (d.status == 1 && d.uri == null && isPdfMime(d.mime))
            return;
        NotificationManager nm = notifyManager();
        if (nm == null) return;
        try {
            boolean ok = d.status == 1;
            String head = ok ? tr("Unduhan selesai",
                    "Download finished")
                : tr("Unduhan gagal", "Download failed");
            String text = d.name + (ok
                ? tr(" \u00b7 " + fmtBytes(Math.max(d.done, d.total))
                        + " \u00b7 folder " + downloadFolderName(),
                    " \u00b7 " + fmtBytes(Math.max(d.done, d.total))
                        + " \u00b7 folder " + downloadFolderName())
                : (d.fail == null || d.fail.isEmpty() ? ""
                    : " \u00b7 " + dlFailText(d.fail)));
            int id = NOTIFY_ID_DOWNLOAD_BASE
                + Math.abs(d.key.hashCode() % 400);
            Intent openApp = new Intent(this, ACTIVITY[active]);
            openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            openApp.putExtra("openDownloads", true);
            PendingIntent listPi = PendingIntent.getActivity(
                this, id + 5000, openApp,
                PendingIntent.FLAG_UPDATE_CURRENT
                    | PendingIntent.FLAG_IMMUTABLE);
            PendingIntent tapPi = listPi;
            if (ok && d.uri != null && !d.uri.isEmpty()) {
                Intent view = new Intent(Intent.ACTION_VIEW);
                view.setDataAndType(Uri.parse(d.uri),
                    d.mime == null || d.mime.isEmpty()
                        ? "*/*" : d.mime);
                view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
                tapPi = PendingIntent.getActivity(this, id, view,
                    PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
            }
            Notification.Builder nb = new Notification.Builder(
                    this, NOTIFY_CHANNEL_DOWNLOAD)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(head)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle()
                    .bigText(text).setBigContentTitle(head))
                .setSubText(tr("Unduhan", "Downloads"))
                .setContentIntent(tapPi)
                .setAutoCancel(true)
                .setGroup(NOTIFY_GROUP_DOWNLOAD)
                .setGroupAlertBehavior(
                    Notification.GROUP_ALERT_CHILDREN)
                .setColor(RED)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setCategory(ok ? Notification.CATEGORY_STATUS
                    : Notification.CATEGORY_ERROR)
                .setVisibility(Notification.VISIBILITY_PRIVATE);
            if (ok && d.uri != null && !d.uri.isEmpty()) {
                nb.addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        this, R.drawable.ic_action_external),
                    tr("Buka file", "Open file"), tapPi).build());
            }
            nb.addAction(new Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(
                    this, R.drawable.ic_action_download),
                tr("Daftar unduhan", "Downloads list"),
                listPi).build());
            nm.notify(id, nb.build());
            notifiedDownloadIds.add(id);
            notifiedDownloadLines.add(0, (ok ? "\u2713 " : "\u2715 ")
                + d.name);
            while (notifiedDownloadLines.size() > 6)
                notifiedDownloadLines.remove(
                    notifiedDownloadLines.size() - 1);
            if (notifiedDownloadIds.size() >= 2) {
                Notification.InboxStyle inbox =
                    new Notification.InboxStyle()
                    .setBigContentTitle(tr("Unduhan",
                        "Downloads"));
                for (String line : notifiedDownloadLines)
                    inbox.addLine(line);
                nm.notify(NOTIFY_ID_DOWNLOAD_SUMMARY,
                    new Notification.Builder(this,
                            NOTIFY_CHANNEL_DOWNLOAD)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(tr("Unduhan",
                        "Downloads"))
                    .setContentText(tr(
                        notifiedDownloadIds.size()
                            + " unduhan baru",
                        notifiedDownloadIds.size()
                            + " new downloads"))
                    .setStyle(inbox)
                    .setGroup(NOTIFY_GROUP_DOWNLOAD)
                    .setGroupSummary(true)
                    .setGroupAlertBehavior(
                        Notification.GROUP_ALERT_CHILDREN)
                    .setColor(RED)
                    .setAutoCancel(true)
                    .setContentIntent(listPi)
                    .build());
            }
        } catch (Throwable ignored) { }
    }
    // Update tersedia: sekali per versi, ketuk membuka
    // Pengaturan (tombol Update ada di sana).
    void postUpdateNotification(String version) {
        if (version == null || !notifyKindEnabled("update"))
            return;
        String seen = readNotifyFile("update-notified.txt");
        if (version.equals(seen == null ? "" : seen.trim())) return;
        NotificationManager nm = notifyManager();
        if (nm == null) return;
        try {
            Intent open = new Intent(this, ACTIVITY[active]);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            open.putExtra("openSettings", true);
            PendingIntent pi = PendingIntent.getActivity(
                this, NOTIFY_ID_UPDATE, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                    | PendingIntent.FLAG_IMMUTABLE);
            String text = tr("Wanna " + version
                    + " tersedia (sekarang " + CURRENT_VERSION
                    + "). Ketuk untuk update dari Pengaturan.",
                "Wanna " + version + " is available (now "
                    + CURRENT_VERSION
                    + "). Tap to update from Settings.");
            Notification n = new Notification.Builder(this,
                    NOTIFY_CHANNEL_UPDATE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(tr("Update tersedia",
                    "Update available"))
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle()
                    .bigText(text))
                .setSubText("Wanna")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setColor(RED)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                        this, R.drawable.ic_action_update),
                    tr("Lihat update", "View update"), pi).build())
                .build();
            nm.notify(NOTIFY_ID_UPDATE, n);
            writeNotifyFile("update-notified.txt", version);
        } catch (Throwable ignored) { }
    }
    // Cek update senyap berkala (maks 12 jam sekali, proses
    // Muse saja) supaya notifikasi update benar-benar datang
    // tanpa membuka Pengaturan dulu. Gagal = diam.
    void maybeCheckUpdateSilently() {
        if (fixedAgent() > 1 || !notifyKindEnabled("update"))
            return;
        String last = readNotifyFile("update-checked.txt");
        long lastAt = 0;
        try {
            if (last != null) lastAt = Long.parseLong(last.trim());
        } catch (Throwable ignored) { }
        if (System.currentTimeMillis() - lastAt < 12L * 3600 * 1000)
            return;
        writeNotifyFile("update-checked.txt",
            String.valueOf(System.currentTimeMillis()));
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                    new URL(UPDATE_MANIFEST).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                String v = jsonString(sb.toString(), "apk_version");
                if (v != null
                        && compareVersions(v, CURRENT_VERSION) > 0) {
                    runOnUiThread(() -> postUpdateNotification(v));
                }
            } catch (Throwable ignored) { }
        }).start();
    }

    // ---------- Unduhan (2.4.0) ----------
    // DownloadListener dipasang di WebView utama semua tab (bawaan +
    // kustom) dan popup login. http/https lewat DownloadManager
    // dengan header Cookie sesi agent ini + User-Agent halaman +
    // Referer, tersimpan di folder Downloads publik, progresnya
    // tampil di notifikasi sistem DownloadManager dan kartu pop-out
    // dekat tombol melayang; selesai -> pop-out ketuk-untuk-buka.
    // blob:/data: tidak bisa diambil DownloadManager, jadi isinya
    // dialirkan dari halaman (fetch blob -> potongan base64 lewat
    // bridge) atau didekode langsung (data:) ke MediaStore Downloads.
    // Konfigurasi WebView tab Muse tidak disentuh sama sekali.

    String safeFileName(String name) {
        if (name == null || name.trim().isEmpty()) return "unduhan";
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return "unduhan";
        }
        if (name.length() > 180) {
            int dot = name.lastIndexOf('.');
            String ext = dot > 0 && name.length() - dot <= 10
                ? name.substring(dot) : "";
            name = name.substring(0, 180 - ext.length()) + ext;
        }
        return name;
    }
    String fmtBytes(long n) {
        if (n < 0) return "?";
        if (n < 1024) return n + " B";
        if (n < 1024 * 1024) return (n / 1024) + " KB";
        return String.format(Locale.US, "%.1f MB", n / 1048576.0);
    }
    void showDownloadPopout(String name, String body, Runnable click,
            long dismissMs) {
        if (dismissedDownloadPopouts.contains(name)) return;
        // Progres (dismissMs 0 dari pemanggil) tidak abadi lagi:
        // maks 20 detik, sesudah itu polling tidak memunculkan
        // ulang; kartu selesai/gagal (8 detik) tetap tampil.
        if (dismissMs <= 0 && expiredDownloadPopouts.contains(name)) return;
        if (dismissMs > 0) expiredDownloadPopouts.remove(name);
        downloadPopoutName = name;
        showCardPopout("Unduhan", name + "\n" + body, click,
            dismissMs <= 0 ? 20000 : dismissMs,
            R.drawable.ic_action_download);
        downloadPopoutName = name;
    }
    void updateDownloadPopout(String name, String body) {
        if (dismissedDownloadPopouts.contains(name)
                || expiredDownloadPopouts.contains(name)) return;
        if (downloadPopoutSub != null && name.equals(downloadPopoutName)
                && popoutView != null) {
            downloadPopoutSub.setText(name + "\n" + body);
        } else {
            showDownloadPopout(name, body, null, 0);
        }
    }
    // Akar APK tidak kedetek (2026-12-11): mime dari
    // server/blob sering application/octet-stream, lalu mime itu
    // dipakai mentah-mentah di MediaStore/SAF (file bisa ketambah
    // .bin) dan di intent buka file (installer tidak match).
    // Nama .apk selalu menang atas mime kiriman.
    static final String APK_MIME =
        "application/vnd.android.package-archive";
    String fileExtension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase(Locale.US);
    }
    String normalizeMime(String name, String mime) {
        String m = mime == null ? ""
            : mime.split(";")[0].trim().toLowerCase(Locale.US);
        String ext = fileExtension(name);
        if ("apk".equals(ext)) return APK_MIME;
        if (m.isEmpty() || "application/octet-stream".equals(m)
                || "*/*".equals(m)) {
            if (!ext.isEmpty()) {
                String byExt = MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(ext);
                if (byExt != null) return byExt;
            }
        }
        return m;
    }
    String normalizeDownloadName(String name, String mime) {
        String n = safeFileName(name);
        String m = mime == null ? ""
            : mime.split(";")[0].trim().toLowerCase(Locale.US);
        if (APK_MIME.equals(m) && !"apk".equals(fileExtension(n))) {
            return n + ".apk";
        }
        if (fileExtension(n).isEmpty() && !m.isEmpty()
                && !"application/octet-stream".equals(m)) {
            String ext = MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(m);
            if (ext != null && !ext.isEmpty()) return n + "." + ext;
        }
        return n;
    }
    Uri findMediaStoreDownload(String displayName) {
        if (displayName == null || displayName.isEmpty()) return null;
        Cursor c = null;
        try {
            c = getContentResolver().query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Downloads._ID},
                MediaStore.Downloads.DISPLAY_NAME + "=?",
                new String[]{displayName}, null);
            if (c != null && c.moveToFirst()) {
                return Uri.withAppendedPath(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    String.valueOf(c.getLong(0)));
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }
    void launchOpenIntent(Uri uri, String mime, String name) {
        try {
            if (APK_MIME.equals(mime) && Build.VERSION.SDK_INT >= 26
                    && !getPackageManager()
                        .canRequestPackageInstalls()) {
                Toast.makeText(this,
                    tr("Izinkan \"Install aplikasi tidak dikenal\" "
                        + "untuk Wanna dulu.",
                       "Allow \"Install unknown apps\" for "
                        + "Wanna first."),
                    Toast.LENGTH_LONG).show();
                try {
                    startActivity(new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
                } catch (Throwable ignored) { }
                return;
            }
            Intent open = new Intent(Intent.ACTION_VIEW);
            open.setDataAndType(uri,
                mime == null || mime.isEmpty() ? "*/*" : mime);
            open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
            // ClipData supaya grant read ikut ke installer/app
            // tujuan, bukan cuma nempel di intent.
            open.setClipData(ClipData.newRawUri(
                name == null ? "file" : name, uri));
            try {
                for (android.content.pm.ResolveInfo ri
                        : getPackageManager().queryIntentActivities(
                            open, 0)) {
                    grantUriPermission(ri.activityInfo.packageName,
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
            } catch (Throwable ignored) { }
            startActivity(open);
        } catch (Throwable e) {
            Toast.makeText(this,
                tr("Tidak ada aplikasi untuk membuka file ini. "
                    + "File ada di folder " + downloadFolderName() + ".",
                   "No app can open this file. It is in folder "
                    + downloadFolderName() + "."),
                Toast.LENGTH_LONG).show();
        }
    }
    void openDownloadedFile(Uri uri, String mime, String name) {
        if (uri == null) return;
        String m = normalizeMime(name, mime);
        if (!"file".equals(uri.getScheme())) {
            launchOpenIntent(uri, m, name);
            return;
        }
        // Jalur DownloadManager lama menyimpan COLUMN_LOCAL_URI
        // file://, yang ditolak Android (FileUriExposed) pas
        // startActivity. Tukar ke content URI MediaStore; APK
        // yang tidak ketemu disalin ke cache update provider.
        File f = new File(uri.getPath() == null ? "" : uri.getPath());
        Uri media = findMediaStoreDownload(f.getName());
        if (media == null && name != null
                && !name.equals(f.getName())) {
            media = findMediaStoreDownload(name);
        }
        if (media != null) {
            launchOpenIntent(media, m, name);
            return;
        }
        if (APK_MIME.equals(m) && f.isFile()) {
            new Thread(() -> {
                try {
                    File dir = new File(getCacheDir(), "updates");
                    if (!dir.exists()) dir.mkdirs();
                    String outName = normalizeDownloadName(
                        name == null || name.isEmpty()
                            ? f.getName() : name, APK_MIME);
                    if (!outName.endsWith(".apk")) outName += ".apk";
                    File out = new File(dir, outName);
                    try (InputStream in = new java.io.FileInputStream(f);
                         OutputStream os = new FileOutputStream(out)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    }
                    Uri content = new Uri.Builder().scheme("content")
                        .authority(UPDATE_AUTHORITY)
                        .appendPath(out.getName()).build();
                    mainHandler.post(
                        () -> launchOpenIntent(content, APK_MIME, name));
                } catch (Throwable e) {
                    mainHandler.post(() -> Toast.makeText(this,
                        tr("File APK tidak bisa dibuka dari sini.",
                           "APK file could not be opened from here."),
                        Toast.LENGTH_LONG).show());
                }
            }).start();
            return;
        }
        Toast.makeText(this,
            tr("File ada di folder " + downloadFolderName() + ".",
               "File is in folder " + downloadFolderName() + "."),
            Toast.LENGTH_LONG).show();
    }

    // ---------- Tab Unduhan ----------
    File downloadsFile() { return new File(getFilesDir(), "downloads.txt"); }
    void loadDownloads() {
        if (downloadsLoaded) return;
        downloadsLoaded = true;
        try {
            File f = downloadsFile();
            if (!f.isFile()) return;
            java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.FileReader(f));
            String line;
            while ((line = br.readLine()) != null) {
                String[] t = line.split("\t", -1);
                if (t.length < 8) continue;
                Dl d = new Dl();
                d.key = t[0]; d.name = t[1]; d.source = t[2];
                d.mime = t[3]; d.uri = t[4];
                d.done = Long.parseLong(t[5]);
                d.total = Long.parseLong(t[6]);
                d.status = Integer.parseInt(t[7]);
                d.time = t.length > 8 ? Long.parseLong(t[8]) : 0;
                d.loc = t.length > 9 ? t[9] : "";
                d.fail = t.length > 10 ? t[10] : "";
                if (d.status == 0) d.status = 2; // proses mati di tengah
                downloads.add(d);
            }
            br.close();
        } catch (Throwable ignored) { }
    }
    void saveDownloads() {
        try {
            StringBuilder sb = new StringBuilder();
            int kept = 0;
            for (Dl d : downloads) {
                if (d.status == 0 || kept >= 60) continue;
                kept++;
                sb.append(d.key).append('\t')
                  .append(d.name.replace('\t', ' ')).append('\t')
                  .append(d.source.replace('\t', ' ')).append('\t')
                  .append(d.mime == null ? "" : d.mime).append('\t')
                  .append(d.uri == null ? "" : d.uri).append('\t')
                  .append(d.done).append('\t').append(d.total).append('\t')
                  .append(d.status).append('\t').append(d.time).append('\t')
                  .append(d.loc == null ? "" : d.loc).append('\t')
                  .append(d.fail == null ? ""
                      : d.fail.replace('\t', ' ')).append('\n');
            }
            java.io.FileWriter fw = new java.io.FileWriter(downloadsFile());
            fw.write(sb.toString()); fw.close();
        } catch (Throwable ignored) { }
    }
    Dl dlRegister(String name, String source, String mime, long total) {
        loadDownloads();
        Dl d = new Dl();
        d.key = "dl" + System.currentTimeMillis() + "-"
            + (int) (Math.random() * 100000);
        d.name = normalizeDownloadName(name, mime);
        d.source = source == null ? "" : source;
        d.loc = downloadLocationUri();
        d.mime = normalizeMime(d.name, mime); d.total = total; d.time = System.currentTimeMillis();
        d.lastProgressAt = d.time;
        downloads.add(0, d);
        return d;
    }
    Dl dlByDm(long id) {
        for (Dl d : downloads) if (d.dmId == id) return d;
        return null;
    }
    void dlFinish(Dl d, int status, String uri, long size) {
        if (d == null) return;
        d.status = status;
        if (uri != null) d.uri = uri;
        if (size > 0) { d.done = size; if (d.total <= 0) d.total = size; }
        if (status == 1 && d.total > 0) d.done = d.total;
        saveDownloads();
        refreshDownloadsPanel();
        if (status == 1 || status == 2) postDownloadNotification(d);
    }
    void dlFail(Dl d, String reason) {
        if (d == null || d.status != 0) return;
        d.fail = reason;
        dlFinish(d, d.cancelled ? 3 : 2, null, -1);
    }
    String dlFailText(String fail) {
        if (fail == null || fail.isEmpty()) return "";
        if (fail.startsWith("timeout"))
            return tr("macet, tidak ada data masuk",
                "stalled, no data received");
        if (fail.startsWith("incomplete"))
            return tr("tidak lengkap", "incomplete")
                + fail.substring("incomplete".length());
        if (fail.startsWith("http"))
            return tr("server menolak ", "server refused ") + fail;
        return fail;
    }
    void refreshDownloadsPanel() {
        if (downloadsDialog != null && downloadsDialog.isShowing()
                && downloadsRefresh != null) downloadsRefresh.run();
    }
    void cancelDownload(Dl d) {
        d.cancelled = true;
        if (d.dmId >= 0) {
            try {
                DownloadManager dm = (DownloadManager)
                    getSystemService(DOWNLOAD_SERVICE);
                if (dm != null) dm.remove(d.dmId);
            } catch (Throwable ignored) { }
            activeDownloads.remove(d.dmId);
            handledDownloads.add(d.dmId);
        }
        dlFinish(d, 3, null, -1);
    }
    String dlStatusText(Dl d) {
        String size = d.total > 0
            ? fmtBytes(d.done) + " / " + fmtBytes(d.total)
            : fmtBytes(d.done);
        String st;
        if (d.status == 0) st = d.total > 0
            ? tr("Mengunduh ", "Downloading ")
                + (d.done * 100 / Math.max(1, d.total)) + "%"
            : tr("Mengunduh…", "Downloading…");
        else if (d.status == 1 && (d.uri == null
                || d.uri.isEmpty()))
            st = tr("Dibuka di viewer, tidak tersimpan",
                "Opened in viewer, not saved");
        else if (d.status == 1) st = tr("Selesai", "Done");
        else if (d.status == 3) st = tr("Dibatalkan", "Cancelled");
        else st = tr("Gagal", "Failed")
            + (d.fail == null || d.fail.isEmpty() ? ""
                : " · " + dlFailText(d.fail));
        return (d.source.isEmpty() ? "" : d.source + " · ")
            + st + " · " + size;
    }
    FrameLayout dlActionBtn(int res, String desc, Runnable act) {
        FrameLayout b = new FrameLayout(this);
        b.setContentDescription(desc);
        b.setClickable(true); b.setFocusable(true);
        ImageView iv = iconView(res, WHITE, 24);
        iv.setLayoutParams(new FrameLayout.LayoutParams(
            dp(24), dp(24), Gravity.CENTER));
        b.addView(iv);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(48)));
        b.setOnClickListener(v -> act.run());
        pressable(b);
        return b;
    }
    // Folder tujuan unduhan: default Downloads publik; pengguna bisa
    // pilih folder sendiri (SAF OpenDocumentTree, izin persisten).
    // Folder custom: blob/data/http ditulis lewat DocumentsContract
    // (DownloadManager tidak bisa menulis ke tree SAF).
    String downloadTreeUri() {
        return prefs == null ? ""
            : prefs.getString("download_tree_uri", "");
    }
    String downloadFolderName() {
        String tree = downloadTreeUri();
        if (tree == null || tree.isEmpty()) return "Downloads";
        String name = prefs.getString("download_tree_name", "");
        return name == null || name.isEmpty()
            ? tr("Folder pilihan", "Chosen folder") : name;
    }
    String downloadLocationUri() {
        String tree = downloadTreeUri();
        if (tree != null && !tree.isEmpty()) {
            try {
                Uri t = Uri.parse(tree);
                return DocumentsContract.buildDocumentUriUsingTree(t,
                    DocumentsContract.getTreeDocumentId(t)).toString();
            } catch (Throwable ignored) { }
        }
        return "content://com.android.externalstorage.documents"
            + "/document/primary%3ADownload";
    }
    void pickDownloadDir() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, DOWNLOAD_DIR_PICK);
        } catch (Throwable e) {
            Toast.makeText(this,
                tr("Pemilih folder tidak bisa dibuka.",
                   "Folder picker could not open."),
                Toast.LENGTH_SHORT).show();
        }
    }
    void handleDownloadDirPicked(Uri tree) {
        if (tree == null) return;
        try {
            getContentResolver().takePersistableUriPermission(tree,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Throwable ignored) { }
        String name = "";
        try {
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree,
                DocumentsContract.getTreeDocumentId(tree));
            Cursor c = getContentResolver().query(doc,
                new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null);
            if (c != null) {
                if (c.moveToFirst()) name = c.getString(0);
                c.close();
            }
        } catch (Throwable ignored) { }
        prefs.edit().putString("download_tree_uri", tree.toString())
            .putString("download_tree_name", name == null ? "" : name)
            .apply();
        Toast.makeText(this,
            tr("Folder tujuan: ", "Download folder: ")
                + downloadFolderName(),
            Toast.LENGTH_SHORT).show();
        refreshDownloadsPanel();
    }
    void openDownloadLocation(Dl d) {
        String loc = d.loc != null && !d.loc.isEmpty()
            ? d.loc : downloadLocationUri();
        try {
            Intent open = new Intent(Intent.ACTION_VIEW);
            open.setDataAndType(Uri.parse(loc),
                "vnd.android.document/directory");
            open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
            open.setClipData(ClipData.newRawUri(
                downloadFolderName(), Uri.parse(loc)));
            startActivity(open);
        } catch (Throwable e) {
            Toast.makeText(this,
                tr("File ada di folder ", "File is in folder ")
                    + downloadFolderName() + ".",
                Toast.LENGTH_LONG).show();
        }
    }
    void showDownloads() {
        loadDownloads();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        clipRounded(box, radiusPanelDp());
        final AlertDialog[] holder = new AlertDialog[1];
        box.addView(dialogHead(R.drawable.ic_action_download,
            tr("Unduhan", "Downloads"), "", holder));
        LinearLayout dirRow = new LinearLayout(this);
        dirRow.setOrientation(LinearLayout.HORIZONTAL);
        dirRow.setGravity(Gravity.CENTER_VERTICAL);
        dirRow.setPadding(dp(4), dp(10), dp(4), dp(2));
        LinearLayout dirTexts = new LinearLayout(this);
        dirTexts.setOrientation(LinearLayout.VERTICAL);
        TextView dirLabel = new TextView(this);
        dirLabel.setText(tr("Folder tujuan", "Download folder"));
        dirLabel.setTextColor(WHITE);
        styleText(dirLabel, 13, true);
        dirTexts.addView(dirLabel);
        final TextView dirName = new TextView(this);
        dirName.setText(downloadFolderName());
        dirName.setTextColor(GREY);
        styleText(dirName, 12, false);
        dirName.setMaxLines(1);
        dirName.setEllipsize(TextUtils.TruncateAt.END);
        dirTexts.addView(dirName);
        dirRow.addView(dirTexts, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView dirChange = new TextView(this);
        dirChange.setText(tr("Ubah", "Change"));
        dirChange.setTextColor(accentInk());
        styleText(dirChange, 13, true);
        dirChange.setPadding(dp(10), dp(10), dp(4), dp(10));
        dirChange.setMinHeight(dp(44));
        dirChange.setGravity(Gravity.CENTER_VERTICAL);
        dirChange.setClickable(true); dirChange.setFocusable(true);
        dirChange.setOnClickListener(v -> pickDownloadDir());
        dirRow.addView(dirChange);
        if (!downloadTreeUri().isEmpty()) {
            TextView dirReset = new TextView(this);
            dirReset.setText("Downloads");
            dirReset.setTextColor(GREY);
            styleText(dirReset, 13, true);
            dirReset.setPadding(dp(10), dp(10), dp(4), dp(10));
            dirReset.setMinHeight(dp(44));
            dirReset.setGravity(Gravity.CENTER_VERTICAL);
            dirReset.setClickable(true); dirReset.setFocusable(true);
            dirReset.setOnClickListener(v -> {
                prefs.edit().remove("download_tree_uri")
                    .remove("download_tree_name").apply();
                dirName.setText(downloadFolderName());
                refreshDownloadsPanel();
            });
            dirRow.addView(dirReset);
        }
        box.addView(dirRow);
        LinearLayout clearRow = new LinearLayout(this);
        clearRow.setOrientation(LinearLayout.HORIZONTAL);
        clearRow.setGravity(Gravity.END);
        TextView clear = new TextView(this);
        clear.setText(tr("Bersihkan selesai", "Clear finished"));
        clear.setTextColor(accentInk());
        styleText(clear, 13, true);
        clear.setPadding(dp(8), dp(10), dp(4), dp(6));
        clear.setMinHeight(dp(44));
        clear.setGravity(Gravity.CENTER_VERTICAL);
        clear.setClickable(true); clear.setFocusable(true);
        clear.setOnClickListener(v -> {
            downloads.removeIf(d -> d.status != 0);
            saveDownloads(); refreshDownloadsPanel();
        });
        clearRow.addView(clear);
        box.addView(clearRow);
        ScrollView scroll = new ScrollView(this);
        styleScroll(scroll);
        downloadsListBox = new LinearLayout(this);
        downloadsListBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(downloadsListBox);
        box.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        downloadsRefresh = () -> {
            if (downloadsListBox == null) return;
            downloadsListBox.removeAllViews();
            if (downloads.isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText(tr("Belum ada unduhan.", "No downloads yet."));
                empty.setTextColor(GREY);
                styleText(empty, 14, false);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, dp(28), 0, dp(28));
                downloadsListBox.addView(empty);
                return;
            }
            for (Dl d : new java.util.ArrayList<>(downloads)) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(10), dp(8), dp(6), dp(8));
                row.setBackground(rowDrawable(false));
                LinearLayout top = new LinearLayout(this);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                FrameLayout tile = new FrameLayout(this);
                fillIconTile(tile, R.drawable.ic_action_download, false);
                top.addView(tile, new LinearLayout.LayoutParams(dp(44), dp(44)));
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(dp(12), 0, dp(4), 0);
                TextView name = new TextView(this);
                name.setText(d.name);
                name.setTextColor(WHITE);
                styleText(name, 15, true);
                name.setMaxLines(1);
                name.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(name);
                TextView sub = new TextView(this);
                sub.setText(dlStatusText(d));
                sub.setTextColor(GREY);
                styleText(sub, 12, false);
                sub.setMaxLines(1);
                sub.setEllipsize(TextUtils.TruncateAt.END);
                sub.setPadding(0, dp(3), 0, 0);
                texts.addView(sub);
                top.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                if (d.status == 1 && d.uri != null && !d.uri.isEmpty()) {
                    top.addView(dlActionBtn(R.drawable.ic_action_external,
                        tr("Buka file", "Open file"),
                        () -> openDownloadedFile(Uri.parse(d.uri), d.mime, d.name)));
                    top.addView(dlActionBtn(R.drawable.ic_action_folder,
                        tr("Buka lokasi file", "Open file location"),
                        () -> openDownloadLocation(d)));
                }
                if (d.status == 0) {
                    top.addView(dlActionBtn(R.drawable.ic_action_close,
                        tr("Batalkan", "Cancel"), () -> cancelDownload(d)));
                } else {
                    top.addView(dlActionBtn(R.drawable.ic_action_close,
                        tr("Hapus dari daftar", "Remove from list"), () -> {
                            downloads.remove(d);
                            saveDownloads(); refreshDownloadsPanel();
                        }));
                }
                row.addView(top);
                if (d.status == 0) {
                    ProgressBar bar = new ProgressBar(this, null,
                        android.R.attr.progressBarStyleHorizontal);
                    bar.setMax(100);
                    bar.setProgress(d.total > 0
                        ? (int) (d.done * 100 / Math.max(1, d.total)) : 0);
                    bar.setIndeterminate(d.total <= 0);
                    bar.setProgressTintList(
                        ColorStateList.valueOf(accentInk()));
                    bar.setProgressBackgroundTintList(
                        ColorStateList.valueOf(alphaOf(GREY, 70)));
                    LinearLayout.LayoutParams blp =
                        new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
                    blp.setMargins(dp(56), dp(8), dp(10), dp(2));
                    row.addView(bar, blp);
                }
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.setMargins(0, dp(6), 0, 0);
                downloadsListBox.addView(row, rlp);
            }
        };
        downloadsRefresh.run();
        downloadsDialog = new AlertDialog.Builder(this)
            .setView(box).create();
        holder[0] = downloadsDialog;
        downloadsDialog.setOnDismissListener(dg -> {
            downloadsListBox = null;
            downloadsRefresh = null;
        });
        downloadsDialog.show();
        styleDialogWindow(downloadsDialog);
        anchorSettingsDialog(downloadsDialog);
        // Poll progres selama panel terbuka.
        Runnable tick = new Runnable() {
            @Override public void run() {
                if (downloadsDialog == null
                        || !downloadsDialog.isShowing()) return;
                refreshDownloadsPanel();
                mainHandler.postDelayed(this, 800);
            }
        };
        mainHandler.postDelayed(tick, 800);
    }
    void registerDownloadReceiver() {
        downloadReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent intent) {
                long id = intent.getLongExtra(
                    DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (id < 0) return;
                // Hanya proses pemilik unduhan yang punya meta;
                // proses lain mengabaikan. Di latar tetap
                // ditangani supaya registry + notifikasi unduhan
                // kita yang bicara (pop-out hanya di depan).
                handleDownloadFinished(id);
            }
        };
        try {
            registerReceiver(downloadReceiver, new IntentFilter(
                DownloadManager.ACTION_DOWNLOAD_COMPLETE));
        } catch (Throwable ignored) { }
    }
    void handleDownloadFinished(long id) {
        if (!handledDownloads.add(id)) return;
        String[] meta = activeDownloads.remove(id);
        // Unduhan dari proses/sesi sebelumnya (mis. selesai saat
        // app ditutup lalu receiver bunyi lagi sesudah restart):
        // jangan munculkan kartu lama.
        if (meta == null) return;
        try {
            DownloadManager dm = (DownloadManager)
                getSystemService(DOWNLOAD_SERVICE);
            if (dm == null) return;
            Cursor c = dm.query(new DownloadManager.Query()
                .setFilterById(id));
            if (c == null) return;
            try {
                if (!c.moveToFirst()) return;
                int status = c.getInt(c.getColumnIndexOrThrow(
                    DownloadManager.COLUMN_STATUS));
                String title = c.getString(c.getColumnIndexOrThrow(
                    DownloadManager.COLUMN_TITLE));
                String name = meta != null ? meta[0]
                    : safeFileName(title);
                String mime = c.getString(c.getColumnIndexOrThrow(
                    DownloadManager.COLUMN_MEDIA_TYPE));
                if (mime == null && meta != null) mime = meta[1];
                mime = normalizeMime(name, mime);
                Dl dlRec = dlByDm(id);
                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    // getUriForDownloadedFile = content:// yang
                    // bisa di-grant ke installer; COLUMN_LOCAL_URI
                    // file:// ditolak Android pas dibuka.
                    Uri uri = null;
                    try { uri = dm.getUriForDownloadedFile(id); }
                    catch (Throwable ignored) { }
                    if (uri == null) {
                        String local = c.getString(
                            c.getColumnIndexOrThrow(
                                DownloadManager.COLUMN_LOCAL_URI));
                        uri = local == null ? null : Uri.parse(local);
                    }
                    if (dlRec != null) {
                        dlRec.mime = mime;
                        dlRec.name = name;
                    }
                    final Uri fUri = uri;
                    final String fMime = mime;
                    dlFinish(dlRec, 1, fUri == null ? null
                        : fUri.toString(), -1);
                    if (isForeground) showDownloadPopout(name,
                        tr("Selesai — ketuk untuk membuka (folder "
                        + downloadFolderName() + ")",
                        "Done — tap to open (folder "
                        + downloadFolderName() + ")"),
                        () -> openDownloadedFile(fUri, fMime, name), 8000);
                } else if (status == DownloadManager.STATUS_FAILED) {
                    int reason = c.getInt(c.getColumnIndexOrThrow(
                        DownloadManager.COLUMN_REASON));
                    if (dlRec != null) dlRec.fail = "kode " + reason;
                    dlFinish(dlRec, 2, null, -1);
                    if (isForeground) showDownloadPopout(name,
                        "Gagal (kode " + reason + "). Coba lagi dari halaman.",
                        null, 8000);
                } else {
                    handledDownloads.remove(id);
                }
            } finally { c.close(); }
        } catch (Throwable ignored) { }
    }
    void pollDownloadProgress(long id, String name) {
        if (handledDownloads.contains(id)
                || !activeDownloads.containsKey(id)) return;
        try {
            DownloadManager dm = (DownloadManager)
                getSystemService(DOWNLOAD_SERVICE);
            if (dm == null) return;
            Cursor c = dm.query(new DownloadManager.Query()
                .setFilterById(id));
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        int status = c.getInt(c.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_STATUS));
                        if (status == DownloadManager.STATUS_SUCCESSFUL
                                || status
                                    == DownloadManager.STATUS_FAILED) {
                            handleDownloadFinished(id);
                            return;
                        }
                        long done = c.getLong(c.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                        long total = c.getLong(c.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                        Dl dlRec = dlByDm(id);
                        if (dlRec != null) {
                            dlRec.done = done;
                            if (total > 0) dlRec.total = total;
                            if (done != dlRec.lastDoneSeen) {
                                dlRec.lastDoneSeen = done;
                                dlRec.lastProgressAt =
                                    System.currentTimeMillis();
                            } else if (System.currentTimeMillis()
                                    - dlRec.lastProgressAt > 120000) {
                                // Macet 2 menit tanpa byte baru:
                                // gagal jujur, bukan 0% selamanya.
                                try { dm.remove(id); }
                                catch (Throwable ignored) { }
                                activeDownloads.remove(id);
                                handledDownloads.add(id);
                                dlFail(dlRec, "timeout");
                                if (isForeground)
                                    showDownloadPopout(name,
                                        tr("Gagal, unduhan macet. "
                                            + "Coba lagi dari halaman.",
                                            "Failed, download stalled. "
                                            + "Try again from the page."),
                                        null, 8000);
                                return;
                            }
                        }
                        if (isForeground) {
                            updateDownloadPopout(name, total > 0
                                ? "Mengunduh " + (done * 100 / total)
                                    + "% (" + fmtBytes(done) + " / "
                                    + fmtBytes(total) + ")"
                                : "Mengunduh " + fmtBytes(done) + "…");
                        }
                    }
                } finally { c.close(); }
            }
        } catch (Throwable ignored) { }
        mainHandler.postDelayed(() -> pollDownloadProgress(id, name), 900);
    }
    // Tulis aliran byte ke MediaStore Downloads (scoped storage aman
    // di targetSdk 35, tanpa izin storage). Mengembalikan Uri file.
    Uri insertDownloadEntry(String name, String mime) throws Exception {
        // Mime salah (octet-stream buat .apk) bikin MediaStore/
        // SAF nambahin .bin di nama file; normalisasi dulu.
        name = normalizeDownloadName(name, mime);
        mime = normalizeMime(name, mime);
        String tree = downloadTreeUri();
        if (tree != null && !tree.isEmpty()) {
            Uri t = Uri.parse(tree);
            Uri parent = DocumentsContract.buildDocumentUriUsingTree(t,
                DocumentsContract.getTreeDocumentId(t));
            Uri uri = DocumentsContract.createDocument(
                getContentResolver(), parent,
                mime == null || mime.isEmpty()
                    ? "application/octet-stream" : mime, name);
            if (uri == null) throw new IllegalStateException("saf");
            return uri;
        }
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(MediaStore.Downloads.MIME_TYPE,
            mime == null || mime.isEmpty()
                ? "application/octet-stream" : mime);
        v.put(MediaStore.Downloads.RELATIVE_PATH,
            Environment.DIRECTORY_DOWNLOADS);
        v.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IllegalStateException("mediastore");
        return uri;
    }
    void finishDownloadEntry(Uri uri) {
        if (uri == null || !"media".equals(uri.getAuthority())) return;
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.IS_PENDING, 0);
            getContentResolver().update(uri, v, null, null);
        } catch (Throwable ignored) { }
    }
    void discardDownloadEntry(Uri uri) {
        if (uri == null) return;
        try {
            if ("media".equals(uri.getAuthority()))
                getContentResolver().delete(uri, null, null);
            else
                DocumentsContract.deleteDocument(
                    getContentResolver(), uri);
        } catch (Throwable ignored) { }
    }
    // Bridge aliran blob: halaman mengirim potongan base64.
    // Akar macet 0% (2026-12-11, Oasis.apk 243 KB):
    // start() dulu di-post async ke main thread, sedangkan
    // chunk()/done() jalan duluan di thread bridge, menemukan
    // stream belum terdaftar, lalu dibuang diam-diam. Sesudah
    // itu start() baru mendaftarkan Dl 0/total dan menunggu
    // chunk yang sudah lewat -> 0% selamanya. Sekarang start()
    // sinkron di thread bridge (UI tetap lewat mainHandler),
    // chunk/done/error yang tetap mendahului ditampung dan
    // diputar ulang, dan watchdog menggagalkan aliran yang
    // 20 detik tidak menerima data (bukan 0% selamanya).
    public class DownloadBridge {
        volatile long downloadIntentAt;
        volatile String downloadIntentName;
        volatile String downloadIntentMime;
        @JavascriptInterface public void markDownloadIntent() {
            downloadIntentAt = System.currentTimeMillis();
            downloadIntentName = null;
            downloadIntentMime = null;
        }
        // Overload opsional: Talk boleh menitipkan nama + mime
        // supaya file hasil cegatan blob:/data: tetap bernama
        // benar (tanpa ini namanya "unduhan" + ekstensi dari
        // mime). Pemanggil tanpa argumen tetap jalan seperti dulu.
        @JavascriptInterface public void markDownloadIntent(
                String name) {
            downloadIntentAt = System.currentTimeMillis();
            downloadIntentName = name;
            downloadIntentMime = null;
        }
        @JavascriptInterface public void markDownloadIntent(
                String name, String mime) {
            downloadIntentAt = System.currentTimeMillis();
            downloadIntentName = name;
            downloadIntentMime = mime;
        }
        final Map<String, Object[]> streams = new HashMap<>();
        final Map<String, java.util.List<String>> pendingChunks =
            new HashMap<>();
        final Set<String> pendingDone = new HashSet<>();
        final Map<String, String> pendingError = new HashMap<>();
        final Map<String, Long> lastActivity = new HashMap<>();
        boolean watchdogOn;

        void armWatchdog() {
            synchronized (streams) {
                if (watchdogOn) return;
                watchdogOn = true;
            }
            mainHandler.postDelayed(new Runnable() {
                @Override public void run() {
                    long now = System.currentTimeMillis();
                    java.util.List<String> stale =
                        new java.util.ArrayList<>();
                    synchronized (streams) {
                        java.util.Iterator<Map.Entry<String, Long>>
                            it = lastActivity.entrySet().iterator();
                        while (it.hasNext()) {
                            Map.Entry<String, Long> e = it.next();
                            if (now - e.getValue() <= 20000) continue;
                            if (streams.containsKey(e.getKey())) {
                                stale.add(e.getKey());
                            } else {
                                // start tidak pernah datang:
                                // buang tampungan, jangan loop.
                                pendingChunks.remove(e.getKey());
                                pendingDone.remove(e.getKey());
                                pendingError.remove(e.getKey());
                                it.remove();
                            }
                        }
                        if (streams.isEmpty()
                                && pendingChunks.isEmpty()
                                && pendingDone.isEmpty()
                                && pendingError.isEmpty()) {
                            watchdogOn = false;
                            return;
                        }
                    }
                    for (String id : stale) error(id, "timeout");
                    mainHandler.postDelayed(this, 5000);
                }
            }, 5000);
        }

        @JavascriptInterface public void failed(String name,
                String msg, String source) {
            // Gagal sebelum start (fetch/CORS/http): belum ada
            // Dl, jadi daftarkan langsung sebagai gagal jujur,
            // bukan hilang diam-diam.
            mainHandler.post(() -> {
                Dl dl = dlRegister(safeFileName(name), source,
                    "", -1);
                dlFail(dl, msg == null ? "fetch" : msg);
                showDownloadPopout(safeFileName(name),
                    tr("Gagal. Coba lagi dari halaman.",
                        "Failed. Try again from the page."),
                    null, 8000);
            });
        }

        // save=1: klik unduh eksplisit, file WAJIB tersimpan ke
        // folder unduhan (PDF juga). save=0: cuma buka viewer.
        @JavascriptInterface public void start(String id, String name,
                String mime, long total, String source, int save) {
            final String fName = normalizeDownloadName(name, mime);
            final String fMime = normalizeMime(fName, mime);
            name = fName;
            mime = fMime;
            synchronized (streams) {
                lastActivity.put(id, System.currentTimeMillis());
                Dl dl = dlRegister(safeFileName(name), source, mime,
                    total);
                try {
                    // Akar PDF nggk tersimpan (2026-12-11
                    // 23:09): blob PDF dialirkan ke cache viewer
                    // saja, panel bilang selesai tapi folder
                    // unduhan kosong. Sekarang unduh eksplisit
                    // ditulis ke folder pilihan/default (SAF/
                    // MediaStore) DAN cache viewer sekaligus.
                    boolean pdf = isPdfMime(mime);
                    boolean saveFile = !pdf || save != 0;
                    Uri uri = saveFile
                        ? insertDownloadEntry(safeFileName(name), mime)
                        : null;
                    File pdfFile = pdf ? new File(pdfCacheDir(),
                        System.currentTimeMillis() + "-"
                            + pdfDisplayName("", name)) : null;
                    OutputStream out = saveFile
                        ? getContentResolver().openOutputStream(uri)
                        : new FileOutputStream(pdfFile);
                    if (out == null)
                        throw new IllegalStateException("out");
                    OutputStream pdfOut = (pdf && saveFile)
                        ? new FileOutputStream(pdfFile) : null;
                    if (uri != null) dl.uri = uri.toString();
                    Object[] st = new Object[]{uri, out,
                        safeFileName(name), mime, 0L, total, dl,
                        pdfFile, pdfOut};
                    streams.put(id, st);
                    mainHandler.post(() -> showDownloadPopout(
                        fName, "Mengunduh 0%", null, 0));
                    // Putar ulang yang mendahului start.
                    java.util.List<String> queued =
                        pendingChunks.remove(id);
                    if (queued != null) {
                        for (String b64 : queued)
                            if (!writeChunk(id, st, b64)) return;
                    }
                    String err = pendingError.remove(id);
                    if (err != null) { error(id, err); return; }
                    if (pendingDone.remove(id)) done(id);
                } catch (Throwable e) {
                    pendingChunks.remove(id);
                    pendingDone.remove(id);
                    pendingError.remove(id);
                    lastActivity.remove(id);
                    mainHandler.post(() -> {
                        dlFail(dl, String.valueOf(e));
                        showDownloadPopout(fName,
                            "Gagal dimulai.", null, 8000);
                    });
                }
            }
            armWatchdog();
        }

        // Tulis satu potongan; false = aliran sudah digagalkan.
        boolean writeChunk(String id, Object[] st, String b64) {
            try {
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                Dl dl = (Dl) st[6];
                if (dl != null && dl.cancelled) {
                    error(id, "cancelled");
                    return false;
                }
                ((OutputStream) st[1]).write(bytes);
                if (st.length > 8 && st[8] != null)
                    ((OutputStream) st[8]).write(bytes);
                st[4] = (Long) st[4] + bytes.length;
                long done = (Long) st[4];
                if (dl != null) {
                    dl.done = done;
                    dl.lastProgressAt = System.currentTimeMillis();
                }
                lastActivity.put(id, System.currentTimeMillis());
                long total = (Long) st[5];
                String name = (String) st[2];
                mainHandler.post(() -> updateDownloadPopout(name,
                    total > 0
                        ? "Mengunduh " + (done * 100 / total) + "% ("
                            + fmtBytes(done) + " / "
                            + fmtBytes(total) + ")"
                        : "Mengunduh " + fmtBytes(done) + "…"));
                return true;
            } catch (Throwable e) {
                error(id, String.valueOf(e));
                return false;
            }
        }

        @JavascriptInterface public void chunk(String id, String b64) {
            synchronized (streams) {
                Object[] st = streams.get(id);
                if (st == null) {
                    // Mendahului start: tampung, jangan dibuang.
                    pendingChunks.computeIfAbsent(id,
                        k -> new java.util.ArrayList<>()).add(b64);
                    lastActivity.put(id,
                        System.currentTimeMillis());
                } else {
                    writeChunk(id, st, b64);
                }
            }
            armWatchdog();
        }

        @JavascriptInterface public void done(String id) {
            Object[] st;
            synchronized (streams) {
                st = streams.remove(id);
                lastActivity.remove(id);
                if (st == null) {
                    pendingDone.add(id);
                    lastActivity.put(id,
                        System.currentTimeMillis());
                    armWatchdog();
                    return;
                }
            }
            try { ((OutputStream) st[1]).close(); }
            catch (Throwable ignored) { }
            if (st.length > 8 && st[8] != null) {
                try { ((OutputStream) st[8]).close(); }
                catch (Throwable ignored) { }
            }
            Uri uri = (Uri) st[0];
            String name = (String) st[2];
            String mime = (String) st[3];
            Dl dlDone = (Dl) st[6];
            File pdfFile = (File) st[7];
            long got = (Long) st[4];
            long total = (Long) st[5];
            // Chunk hilang tidak boleh jadi "selesai" file kosong.
            if (total > 0 && got != total) {
                if (uri != null) discardDownloadEntry(uri);
                if (pdfFile != null) pdfFile.delete();
                mainHandler.post(() -> {
                    dlFail(dlDone, "incomplete " + fmtBytes(got)
                        + " / " + fmtBytes(total));
                    showDownloadPopout(name,
                        tr("Gagal, file tidak lengkap. Coba lagi.",
                            "Failed, incomplete file. Try again."),
                        null, 8000);
                });
                return;
            }
            if (pdfFile != null) {
                // Unduh eksplisit: lepas IS_PENDING dulu, catat
                // uri nyata, baru buka viewer dari cache.
                if (uri != null) finishDownloadEntry(uri);
                final Uri fUri = uri;
                mainHandler.post(() -> {
                    dlFinish(dlDone, 1,
                        fUri == null ? null : fUri.toString(), got);
                    if (fUri != null) showDownloadPopout(name,
                        tr("Tersimpan di folder "
                            + downloadFolderName()
                            + " — ketuk untuk membuka file.",
                            "Saved in folder "
                            + downloadFolderName()
                            + " — tap to open the file."),
                        () -> openDownloadedFile(fUri, mime, name),
                        8000);
                    pdfGen++;
                    openPdfFile(pdfFile, pdfDisplayName("", name));
                });
                return;
            }
            finishDownloadEntry(uri);
            mainHandler.post(() -> dlFinish(dlDone, 1,
                uri.toString(), got));
            mainHandler.post(() -> showDownloadPopout(name,
                tr("Selesai — ketuk untuk membuka (folder "
                        + downloadFolderName() + ")",
                        "Done — tap to open (folder "
                        + downloadFolderName() + ")"),
                () -> openDownloadedFile(uri, mime, name), 8000));
        }

        @JavascriptInterface public void error(String id, String msg) {
            Object[] st;
            synchronized (streams) {
                st = streams.remove(id);
                lastActivity.remove(id);
                if (st == null) {
                    // Mendahului start: ingat, start akan
                    // menggagalkannya; watchdog membersihkan
                    // kalau start tidak pernah datang.
                    if (!pendingDone.contains(id)) {
                        pendingError.put(id, msg);
                        lastActivity.put(id,
                            System.currentTimeMillis());
                        armWatchdog();
                    }
                    return;
                }
            }
            try { ((OutputStream) st[1]).close(); }
            catch (Throwable ignored) { }
            if (st.length > 8 && st[8] != null) {
                try { ((OutputStream) st[8]).close(); }
                catch (Throwable ignored) { }
            }
            if (st[0] != null) discardDownloadEntry((Uri) st[0]);
            if (st[7] instanceof File) ((File) st[7]).delete();
            String name = (String) st[2];
            Dl dlErr = (Dl) st[6];
            mainHandler.post(() -> {
                dlFail(dlErr, msg);
                showDownloadPopout(name,
                    dlErr != null && dlErr.cancelled
                        ? tr("Dibatalkan.", "Cancelled.")
                        : tr("Gagal. Coba lagi dari halaman.",
                            "Failed. Try again from the page."),
                    null, 8000);
            });
        }
    }
    final DownloadBridge downloadBridge = new DownloadBridge();
    void startBlobDownload(WebView view, String url, String name,
            String mime, String source) {
        startBlobDownload(view, url, name, mime, source, true);
    }
    void startBlobDownload(WebView view, String url, String name,
            String mime, String source, boolean save) {
        String id = "dl" + System.currentTimeMillis() + "-" + (int) (Math.random() * 1000000);
        String js = "(async()=>{let started=false;try{"
            + "const r=await fetch(" + jsQuote(url) + ");"
            + "if(!r.ok)throw new Error('http '+r.status);"
            + "const buf=new Uint8Array(await r.arrayBuffer());"
            + "let hm=(r.headers.get('content-type')||'')"
            + ".split(';')[0];"
            + "WannaDownload.start(" + jsQuote(id) + ","
            + jsQuote(name) + ",hm&&hm!=='application/octet-stream'"
            + "?hm:" + jsQuote(mime == null ? "" : mime)
            + ",buf.length," + jsQuote(source == null ? "" : source)
            + "," + (save ? "1" : "0") + ");"
            + "started=true;const CH=65536;"
            + "for(let i=0;i<buf.length;i+=CH){"
            + "let bin='';const part=buf.subarray(i,i+CH);"
            + "for(let j=0;j<part.length;j+=8192){"
            + "bin+=String.fromCharCode.apply(null,"
            + "part.subarray(j,j+8192));}"
            + "WannaDownload.chunk(" + jsQuote(id) + ",btoa(bin));"
            + "await new Promise(res=>setTimeout(res,0));}"
            + "WannaDownload.done(" + jsQuote(id) + ");"
            + "}catch(e){if(started)WannaDownload.error(" + jsQuote(id)
            + ",String(e));else WannaDownload.failed("
            + jsQuote(name) + ",String(e),"
            + jsQuote(source == null ? "" : source) + ");}})();";
        try { view.evaluateJavascript(js, null); }
        catch (Throwable e) {
            showDownloadPopout(name, "Gagal dimulai.", null, 8000);
        }
    }
    String jsQuote(String s) {
        if (s == null) s = "";
        return "'" + s.replace("\\", "\\\\").replace("'", "\\'")
            .replace("\n", "\\n").replace("\r", "\\r") + "'";
    }
    void startDataDownload(String url, String name, String mime,
            String source) {
        name = normalizeDownloadName(name, mime);
        mime = normalizeMime(name, mime);
        final String fName = name;
        final String fMime = mime;
        Dl dl = dlRegister(name, source, mime, -1);
        showDownloadPopout(fName, "Mengunduh…", null, 0);
        new Thread(() -> {
            Uri uri = null;
            try {
                int comma = url.indexOf(',');
                if (comma < 0) throw new IllegalStateException("data");
                String head = url.substring(0, comma);
                String data = url.substring(comma + 1);
                byte[] bytes = head.contains(";base64")
                    ? Base64.decode(data, Base64.DEFAULT)
                    : URLDecoder.decode(data, "UTF-8")
                        .getBytes("UTF-8");
                uri = insertDownloadEntry(fName, fMime);
                try (OutputStream out = getContentResolver()
                        .openOutputStream(uri)) {
                    if (out == null) throw new IllegalStateException("out");
                    out.write(bytes);
                }
                finishDownloadEntry(uri);
                final Uri fUri = uri;
                final long fSize = bytes.length;
                mainHandler.post(() -> {
                    dlFinish(dl, 1, fUri.toString(), fSize);
                    showDownloadPopout(fName,
                    tr("Selesai — ketuk untuk membuka (folder "
                        + downloadFolderName() + ")",
                        "Done — tap to open (folder "
                        + downloadFolderName() + ")"),
                    () -> openDownloadedFile(fUri, fMime, fName), 8000);
                });
            } catch (Throwable e) {
                if (uri != null) discardDownloadEntry(uri);
                mainHandler.post(() -> {
                    dlFail(dl, String.valueOf(e));
                    showDownloadPopout(fName,
                    "Gagal. Coba lagi dari halaman.", null, 8000);
                });
            }
        }).start();
    }
    // ---------- Viewer PDF native ----------
    // Diagnosis (2.13.20): pinch WebView sudah nyala di
    // configureWebView, tapi Android WebView tidak punya renderer
    // PDF bawaan (beda Chrome), jadi navigasi .pdf tidak tampil
    // atau malah jadi unduhan; pinch tidak menolong. Viewer ini
    // mengunduh PDF ke cache dengan cookie/UA sesi agent yang
    // sama seperti attachDownloadListener, lalu render per
    // halaman dengan PdfRenderer. Hanya halaman terlihat +
    // tetangga yang bitmap-nya disimpan (RAM hemat), skala
    // bitmap dibatasi walau zoom tampilan sampai 500%.
    boolean isPdfMime(String mime) {
        if (mime == null) return false;
        String m = mime.split(";")[0].trim().toLowerCase(Locale.US);
        return "application/pdf".equals(m);
    }
    boolean isPdfUrl(Uri u) {
        if (u == null) return false;
        String scheme = u.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return false;
        }
        String path = u.getPath();
        return path != null
            && path.toLowerCase(Locale.US).endsWith(".pdf");
    }
    String pdfDisplayName(String url, String name) {
        String n = safeFileName(name == null || name.trim().isEmpty()
            ? URLUtil.guessFileName(url, null, "application/pdf")
            : name);
        if (!n.toLowerCase(Locale.US).endsWith(".pdf")) n += ".pdf";
        return n;
    }
    File pdfCacheDir() {
        File d = new File(getCacheDir(), "pdf-viewer");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    // Overlay pemuatan dulu supaya ketukan PDF langsung terasa
    // ditangani; unduhan jalan di thread latar.
    void openPdfUrl(String url, String ua, String name,
            String referer, Agent a) {
        final String display = pdfDisplayName(url, name);
        final int gen = ++pdfGen;
        closePdfRendererOnly();
        if (pdfCacheFile != null) {
            pdfCacheFile.delete();
            pdfCacheFile = null;
        }
        showPdfOverlay(display, null);
        if (pdfPageLabel != null) {
            pdfPageLabel.setText(tr("Mengunduh PDF…",
                "Downloading PDF…"));
        }
        new Thread(() -> {
            File out = null;
            try {
                String cur = url;
                HttpURLConnection conn = null;
                for (int hop = 0; hop < 6; hop++) {
                    conn = (HttpURLConnection)
                        new URL(cur).openConnection();
                    conn.setInstanceFollowRedirects(false);
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(60000);
                    if (ua != null && !ua.isEmpty()) {
                        conn.setRequestProperty("User-Agent", ua);
                    }
                    // Cookie sesi agent ini saja, dihitung ulang
                    // per hop supaya tidak bocor ke host redirect.
                    String cookie = CookieManager.getInstance()
                        .getCookie(cur);
                    if (cookie != null && !cookie.isEmpty()) {
                        conn.setRequestProperty("Cookie", cookie);
                    }
                    if (hop == 0 && referer != null
                            && (referer.startsWith("http://")
                                || referer.startsWith("https://"))) {
                        conn.setRequestProperty("Referer", referer);
                    }
                    int code = conn.getResponseCode();
                    if (code >= 300 && code < 400) {
                        String loc = conn.getHeaderField("Location");
                        conn.disconnect();
                        if (loc == null) {
                            throw new IllegalStateException("redirect");
                        }
                        cur = new URL(new URL(cur), loc).toString();
                        continue;
                    }
                    if (code < 200 || code >= 300) {
                        throw new IllegalStateException("http " + code);
                    }
                    break;
                }
                if (conn == null) {
                    throw new IllegalStateException("no connection");
                }
                long total = conn.getContentLengthLong();
                out = new File(pdfCacheDir(),
                    gen + "-" + display);
                long done = 0;
                byte[] head = new byte[5];
                int headLen = 0;
                try (InputStream in = conn.getInputStream();
                        OutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (gen != pdfGen) {
                            throw new IllegalStateException("cancelled");
                        }
                        if (headLen < 5) {
                            int take = Math.min(5 - headLen, n);
                            System.arraycopy(buf, 0, head, headLen, take);
                            headLen += take;
                        }
                        done += n;
                        if (done > 100L * 1024 * 1024) {
                            throw new IllegalStateException("too big");
                        }
                        os.write(buf, 0, n);
                        final long d = done;
                        if (total > 0) {
                            mainHandler.post(() -> {
                                if (gen == pdfGen
                                        && pdfPageLabel != null) {
                                    pdfPageLabel.setText(tr(
                                        "Mengunduh PDF… ",
                                        "Downloading PDF… ")
                                        + (d * 100 / total) + "%");
                                }
                            });
                        }
                    }
                } finally {
                    conn.disconnect();
                }
                // Halaman login/error HTML yang menyamar PDF
                // ditolak di sini, bukan crash di PdfRenderer.
                if (headLen < 5 || head[0] != '%'
                        || head[1] != 'P' || head[2] != 'D'
                        || head[3] != 'F' || head[4] != '-') {
                    throw new IllegalStateException("not pdf");
                }
                final File f = out;
                mainHandler.post(() -> {
                    if (gen != pdfGen) { f.delete(); return; }
                    openPdfFile(f, display);
                });
            } catch (Throwable e) {
                if (out != null) out.delete();
                mainHandler.post(() -> {
                    if (gen != pdfGen) return;
                    closePdfViewer();
                    showDownloadPopout(display, tr(
                        "PDF gagal dibuka. Coba lagi dari halaman.",
                        "Could not open the PDF. Try again from the page."),
                        null, 8000);
                });
            }
        }).start();
    }
    void openPdfData(String url, String name) {
        final String display = pdfDisplayName(url, name);
        final int gen = ++pdfGen;
        closePdfRendererOnly();
        showPdfOverlay(display, null);
        new Thread(() -> {
            try {
                int comma = url.indexOf(',');
                if (comma < 0) throw new IllegalStateException("data");
                String head = url.substring(0, comma);
                String data = url.substring(comma + 1);
                byte[] bytes = head.contains(";base64")
                    ? Base64.decode(data, Base64.DEFAULT)
                    : URLDecoder.decode(data, "UTF-8")
                        .getBytes("UTF-8");
                File f = new File(pdfCacheDir(), gen + "-" + display);
                try (OutputStream os = new FileOutputStream(f)) {
                    os.write(bytes);
                }
                mainHandler.post(() -> {
                    if (gen != pdfGen) { f.delete(); return; }
                    openPdfFile(f, display);
                });
            } catch (Throwable e) {
                mainHandler.post(() -> {
                    if (gen != pdfGen) return;
                    closePdfViewer();
                    showDownloadPopout(display, tr(
                        "PDF gagal dibuka. Coba lagi dari halaman.",
                        "Could not open the PDF. Try again from the page."),
                        null, 8000);
                });
            }
        }).start();
    }
    void openPdfFile(File f, String display) {
        try {
            closePdfRendererOnly();
            pdfCacheFile = f;
            pdfFd = ParcelFileDescriptor.open(f,
                ParcelFileDescriptor.MODE_READ_ONLY);
            pdfRenderer = new PdfRenderer(pdfFd);
            int count = pdfRenderer.getPageCount();
            if (count <= 0) throw new IllegalStateException("empty");
            int[] pw = new int[count];
            int[] ph = new int[count];
            for (int i = 0; i < count; i++) {
                PdfRenderer.Page p = pdfRenderer.openPage(i);
                pw[i] = Math.max(1, p.getWidth());
                ph[i] = Math.max(1, p.getHeight());
                p.close();
            }
            PdfCanvasView canvas = new PdfCanvasView(pw, ph);
            showPdfOverlay(display, canvas);
            updatePdfLabels();
        } catch (Throwable e) {
            closePdfViewer();
            showDownloadPopout(display, tr(
                "PDF gagal dibuka. Coba lagi dari halaman.",
                "Could not open the PDF. Try again from the page."),
                null, 8000);
        }
    }
    LinearLayout pdfIconButton(int res, String label, String text) {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(surfaceDrawable());
        clipRounded(btn, radiusButtonDp());
        btn.setMinimumWidth(dp(40));
        btn.setMinimumHeight(dp(44));
        btn.setPadding(dp(text == null ? 6 : 10), dp(6),
            dp(text == null ? 6 : 10), dp(6));
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setContentDescription(label);
        btn.addView(iconView(res, WHITE, 22));
        if (text != null) {
            // Ikon maximize tidak universal: label terlihat
            // wajib (RP-58), beda minus/plus/X yang berdiri
            // sendiri tanpa label (RP-57).
            TextView tv = new TextView(this);
            tv.setText(text);
            tv.setTextColor(WHITE);
            styleText(tv, 13, true);
            tv.setPadding(dp(5), 0, 0, 0);
            btn.addView(tv);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        lp.setMargins(dp(3), 0, dp(3), 0);
        btn.setLayoutParams(lp);
        return btn;
    }
    // canvas null = keadaan memuat (spinner + label unduhan).
    void showPdfOverlay(String display, PdfCanvasView canvas) {
        if (pdfOverlay != null && rootLayout != null) {
            rootLayout.removeView(pdfOverlay);
        }
        if (pdfCanvas != null && pdfCanvas != canvas) {
            pdfCanvas.release();
        }
        pdfCanvas = canvas;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BLACK);
        root.setClickable(true);
        root.setFocusable(true);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(panelDrawable());
        applyGlassBlur(bar);
        bar.setPadding(dp(12), dp(8), dp(8), dp(8));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(display);
        title.setTextColor(WHITE);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        styleText(title, 14, true);
        titles.addView(title);
        pdfPageLabel = new TextView(this);
        pdfPageLabel.setTextColor(GREY);
        styleText(pdfPageLabel, 12, false);
        titles.addView(pdfPageLabel);
        bar.addView(titles, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout minus = pdfIconButton(
            R.drawable.ic_action_minus,
            tr("Perkecil", "Zoom out"), null);
        minus.setOnClickListener(v -> {
            if (pdfCanvas != null) pdfCanvas.zoomStep(1f / 1.25f);
        });
        bar.addView(minus);
        pdfZoomLabel = new TextView(this);
        pdfZoomLabel.setText("100%");
        pdfZoomLabel.setTextColor(WHITE);
        pdfZoomLabel.setGravity(Gravity.CENTER);
        styleText(pdfZoomLabel, 13, true);
        // Persen selalu kelihatan di toolbar; ketuk = reset
        // 100%/pas lebar (sama tombol Pas).
        pdfZoomLabel.setBackground(chipDrawable(false));
        clipRounded(pdfZoomLabel, radiusChipDp());
        pdfZoomLabel.setClickable(true);
        pdfZoomLabel.setFocusable(true);
        pdfZoomLabel.setContentDescription(tr(
            "Reset zoom 100%", "Reset zoom to 100%"));
        pdfZoomLabel.setOnClickListener(v -> {
            if (pdfCanvas != null) pdfCanvas.resetZoom();
        });
        bar.addView(pdfZoomLabel, new LinearLayout.LayoutParams(
            dp(54), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout plus = pdfIconButton(
            R.drawable.ic_action_plus,
            tr("Perbesar", "Zoom in"), null);
        plus.setOnClickListener(v -> {
            if (pdfCanvas != null) pdfCanvas.zoomStep(1.25f);
        });
        bar.addView(plus);
        LinearLayout fit = pdfIconButton(
            R.drawable.ic_action_maximize,
            tr("Pas lebar layar", "Fit to width"),
            tr("Pas", "Fit"));
        fit.setOnClickListener(v -> {
            if (pdfCanvas != null) pdfCanvas.resetZoom();
        });
        bar.addView(fit);
        LinearLayout close = pdfIconButton(
            R.drawable.ic_action_close,
            tr("Tutup PDF", "Close PDF"), null);
        close.setOnClickListener(v -> closePdfViewer());
        bar.addView(close);
        root.addView(bar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));
        if (canvas != null) {
            root.addView(canvas, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            FrameLayout wait = new FrameLayout(this);
            ProgressBar spinner = new ProgressBar(this);
            spinner.setIndeterminateTintList(
                ColorStateList.valueOf(RED));
            wait.addView(spinner, new FrameLayout.LayoutParams(
                dp(48), dp(48), Gravity.CENTER));
            root.addView(wait, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        pdfOverlay = root;
        if (rootLayout != null) {
            rootLayout.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
            root.bringToFront();
        }
    }
    void updatePdfLabels() {
        if (pdfCanvas == null) return;
        if (pdfZoomLabel != null) {
            pdfZoomLabel.setText(
                Math.round(pdfCanvas.zoom * 100) + "%");
        }
        if (pdfPageLabel != null) {
            pdfPageLabel.setText(tr("Halaman ", "Page ")
                + (pdfCanvas.currentPage + 1) + " / "
                + pdfCanvas.pageW.length);
        }
    }
    void closePdfRendererOnly() {
        if (pdfRenderer != null) {
            try { pdfRenderer.close(); } catch (Throwable ignored) { }
            pdfRenderer = null;
        }
        if (pdfFd != null) {
            try { pdfFd.close(); } catch (Throwable ignored) { }
            pdfFd = null;
        }
    }
    void closePdfViewer() {
        pdfGen++;
        if (pdfCanvas != null) { pdfCanvas.release(); pdfCanvas = null; }
        closePdfRendererOnly();
        if (pdfOverlay != null && rootLayout != null) {
            rootLayout.removeView(pdfOverlay);
        }
        pdfOverlay = null;
        pdfZoomLabel = null;
        pdfPageLabel = null;
        if (pdfCacheFile != null) {
            pdfCacheFile.delete();
            pdfCacheFile = null;
        }
    }
    // Kanvas halaman: scroll vertikal, pan saat zoom, pinch ke
    // titik cubit, ketuk dua kali 100% <-> 250%.
    class PdfCanvasView extends View {
        final int[] pageW;
        final int[] pageH;
        final int maxPageW;
        final Map<Integer, Bitmap> cache = new HashMap<>();
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint bitmapPaint = new Paint(
            Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float zoom = 1f;
        float offX = 0f;
        float offY = 0f;
        float renderBucket = 1f;
        int currentPage = 0;
        float lastX, lastY, downX, downY;
        float pinchStartDist, pinchStartZoom;
        long downAt, lastTapAt;
        float lastTapX, lastTapY;
        PdfCanvasView(int[] pw, int[] ph) {
            super(MainActivity.this);
            pageW = pw;
            pageH = ph;
            int m = 1;
            for (int w : pw) m = Math.max(m, w);
            maxPageW = m;
            setBackgroundColor(BLACK);
            setClickable(true);
            setFocusable(true);
            // Pinch manual saja (lihat onTouchEvent).
            // ScaleGestureDetector dulu dipasang barengan:
            // dua-duanya mengubah zoom di MOVE yang sama
            // (detector inkremental, manual absolut) jadi
            // saling menimpa dan zoom terasa macet/nyangkut.
        }
        float baseScale() {
            return Math.max(0.01f,
                (getWidth() - dp(24)) / (float) maxPageW);
        }
        float contentHeight() {
            float s = baseScale() * zoom;
            float h = dp(12) * zoom;
            for (int ph1 : pageH) h += ph1 * s + dp(12) * zoom;
            return h;
        }
        float contentWidth() {
            return maxPageW * baseScale() * zoom + dp(24);
        }
        void clampOffsets() {
            float cw = contentWidth();
            float ch = contentHeight();
            float marginX = dp(48);
            float marginY = dp(48);
            offX = Math.max(Math.min(0f, getWidth() - cw) - marginX,
                Math.min(Math.max(0f, getWidth() - cw) + marginX, offX));
            offY = Math.max(Math.min(0f, getHeight() - ch) - marginY,
                Math.min(Math.max(0f, getHeight() - ch) + marginY, offY));
        }
        void zoomAt(float fx, float fy, float target) {
            float nz = Math.max(1f, Math.min(5f, target));
            if (Math.abs(nz - zoom) < 0.001f) return;
            float cx = (fx - offX) / zoom;
            float cy = (fy - offY) / zoom;
            zoom = nz;
            offX = fx - cx * zoom;
            offY = fy - cy * zoom;
            clampOffsets();
            updatePdfLabels();
            invalidate();
        }
        void zoomStep(float factor) {
            zoomAt(getWidth() / 2f, getHeight() / 2f, zoom * factor);
        }
        void resetZoom() {
            zoom = 1f;
            offX = 0f;
            offY = 0f;
            clampOffsets();
            updatePdfLabels();
            invalidate();
        }
        @Override protected void onSizeChanged(int w, int h,
                int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            clampOffsets();
        }
        Bitmap renderPage(int i) {
            float bucket = zoom <= 1.25f ? 1f
                : zoom <= 2f ? 1.75f : 2.5f;
            if (bucket != renderBucket) {
                renderBucket = bucket;
                for (Bitmap b : cache.values()) b.recycle();
                cache.clear();
            }
            Bitmap hit = cache.get(i);
            if (hit != null && !hit.isRecycled()) return hit;
            if (pdfRenderer == null) return null;
            float scale = baseScale() * bucket;
            int bw = Math.max(1, Math.min(2200,
                Math.round(pageW[i] * scale)));
            int bh = Math.max(1, Math.round(
                bw * (pageH[i] / (float) pageW[i])));
            if (bh > 3000) {
                bh = 3000;
                bw = Math.max(1, Math.round(
                    bh * (pageW[i] / (float) pageH[i])));
            }
            try {
                Bitmap bmp = Bitmap.createBitmap(bw, bh,
                    Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE);
                PdfRenderer.Page page = pdfRenderer.openPage(i);
                try {
                    page.render(bmp, null, null,
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                } finally {
                    page.close();
                }
                cache.put(i, bmp);
                return bmp;
            } catch (OutOfMemoryError oom) {
                for (Bitmap b : cache.values()) b.recycle();
                cache.clear();
                return null;
            } catch (Throwable e) {
                return null;
            }
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            c.drawColor(BLACK);
            if (getWidth() == 0) return;
            clampOffsets();
            float s = baseScale() * zoom;
            float y = offY + dp(12) * zoom;
            int firstVisible = -1;
            int lastVisible = -1;
            for (int i = 0; i < pageW.length; i++) {
                float dw = pageW[i] * s;
                float dh = pageH[i] * s;
                float x = offX + (contentWidth() - dw) / 2f;
                if (y + dh >= 0 && y <= getHeight()) {
                    if (firstVisible < 0) firstVisible = i;
                    lastVisible = i;
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.WHITE);
                    c.drawRect(x, y, x + dw, y + dh, paint);
                    Bitmap bmp = renderPage(i);
                    if (bmp != null) {
                        c.drawBitmap(bmp, null,
                            new RectF(x, y, x + dw, y + dh),
                            bitmapPaint);
                    }
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(1));
                    paint.setColor(alphaOf(GREY, 120));
                    c.drawRect(x, y, x + dw, y + dh, paint);
                }
                y += dh + dp(12) * zoom;
            }
            if (firstVisible >= 0) {
                // RAM: simpan hanya terlihat +- 1 halaman.
                java.util.Iterator<Map.Entry<Integer, Bitmap>> it =
                    cache.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<Integer, Bitmap> e = it.next();
                    if (e.getKey() < firstVisible - 1
                            || e.getKey() > lastVisible + 1) {
                        e.getValue().recycle();
                        it.remove();
                    }
                }
                if (currentPage != firstVisible) {
                    currentPage = firstVisible;
                    mainHandler.post(() -> updatePdfLabels());
                }
            }
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            // Cubit manual: ScaleGestureDetector di tablet
            // tidak memicu zoom PDF (laporan 2026-12-09
            // 19:07) dan memasang dua-duanya membuat zoom
            // saling menimpa. Rasio jarak dua jari langsung
            // jadi zoom absolut ke titik tengah cubit,
            // clamp 100%-500% di zoomAt.
            if (e.getPointerCount() >= 2) {
                float dx = e.getX(0) - e.getX(1);
                float dy = e.getY(0) - e.getY(1);
                float dist = (float) Math.hypot(dx, dy);
                if (e.getActionMasked()
                        == MotionEvent.ACTION_POINTER_DOWN
                        || pinchStartDist <= 0) {
                    pinchStartDist = dist;
                    pinchStartZoom = zoom;
                } else if (e.getActionMasked()
                        == MotionEvent.ACTION_MOVE
                        && pinchStartDist > 0) {
                    zoomAt((e.getX(0) + e.getX(1)) / 2f,
                        (e.getY(0) + e.getY(1)) / 2f,
                        pinchStartZoom * dist / pinchStartDist);
                }
                if (e.getActionMasked()
                        == MotionEvent.ACTION_POINTER_UP) {
                    pinchStartDist = 0;
                    // Jari yang tersisa jadi acuan pan berikutnya,
                    // kalau tidak halaman melompat dari lastX/Y
                    // basi sebelum cubit.
                    int idx = e.getActionIndex() == 0 ? 1 : 0;
                    if (idx < e.getPointerCount()) {
                        lastX = downX = e.getX(idx);
                        lastY = downY = e.getY(idx);
                        downAt = System.currentTimeMillis();
                    }
                }
                return true;
            }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastX = downX = e.getX();
                    lastY = downY = e.getY();
                    downAt = System.currentTimeMillis();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (e.getPointerCount() == 1) {
                        offX += e.getX() - lastX;
                        offY += e.getY() - lastY;
                        clampOffsets();
                        invalidate();
                    }
                    lastX = e.getX();
                    lastY = e.getY();
                    return true;
                case MotionEvent.ACTION_UP: {
                    pinchStartDist = 0;
                    long now = System.currentTimeMillis();
                    float moved = Math.abs(e.getX() - downX)
                        + Math.abs(e.getY() - downY);
                    if (moved < dp(12) && now - downAt < 300) {
                        if (now - lastTapAt < 350
                                && Math.abs(e.getX() - lastTapX)
                                    < dp(40)
                                && Math.abs(e.getY() - lastTapY)
                                    < dp(40)) {
                            zoomAt(e.getX(), e.getY(),
                                zoom > 1.05f ? 1f : 2.5f);
                            lastTapAt = 0;
                        } else {
                            lastTapAt = now;
                            lastTapX = e.getX();
                            lastTapY = e.getY();
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_POINTER_UP: {
                    int idx = e.getActionIndex() == 0 ? 1 : 0;
                    if (idx < e.getPointerCount()) {
                        lastX = e.getX(idx);
                        lastY = e.getY(idx);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    pinchStartDist = 0;
                    lastTapAt = 0;
                    return true;
                default:
                    return true;
            }
        }
        void release() {
            for (Bitmap b : cache.values()) b.recycle();
            cache.clear();
        }
    }

    // Unduhan http ke folder pilihan (SAF): DownloadManager tidak
    // bisa menulis ke tree SAF, jadi aliran sendiri dengan header
    // sesi yang sama. Progres/batal lewat registry Dl yang sama.
    void startHttpDownloadToFolder(String url, String ua, String name,
            String mime, long len, Agent a, String referer) {
        name = normalizeDownloadName(name, mime);
        mime = normalizeMime(name, mime);
        final String fName = name;
        final String fMime = mime;
        Dl dl = dlRegister(name, a.name, mime, len);
        showDownloadPopout(fName, "Mengunduh…", null, 0);
        new Thread(() -> {
            Uri uri = null;
            java.net.HttpURLConnection conn = null;
            try {
                conn = (java.net.HttpURLConnection)
                    new java.net.URL(url).openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(30000);
                if (ua != null && !ua.isEmpty())
                    conn.setRequestProperty("User-Agent", ua);
                String cookie = CookieManager.getInstance()
                    .getCookie(url);
                if (cookie != null && !cookie.isEmpty())
                    conn.setRequestProperty("Cookie", cookie);
                if (referer != null && (referer.startsWith("http://")
                        || referer.startsWith("https://")))
                    conn.setRequestProperty("Referer", referer);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300)
                    throw new IllegalStateException("http " + code);
                long total = conn.getContentLengthLong();
                if (total > 0) dl.total = total;
                uri = insertDownloadEntry(fName, fMime);
                long done = 0;
                try (java.io.InputStream in = conn.getInputStream();
                     OutputStream out = getContentResolver()
                         .openOutputStream(uri)) {
                    if (out == null)
                        throw new IllegalStateException("out");
                    byte[] buf = new byte[65536];
                    int n;
                    long lastPop = 0;
                    while ((n = in.read(buf)) > 0) {
                        if (dl.cancelled)
                            throw new IllegalStateException("cancelled");
                        out.write(buf, 0, n);
                        done += n;
                        dl.done = done;
                        long now = System.currentTimeMillis();
                        if (now - lastPop >= 900) {
                            lastPop = now;
                            final long fDone = done;
                            mainHandler.post(() -> {
                                updateDownloadPopout(fName, dl.total > 0
                                    ? "Mengunduh "
                                        + (fDone * 100 / dl.total) + "% ("
                                        + fmtBytes(fDone) + " / "
                                        + fmtBytes(dl.total) + ")"
                                    : "Mengunduh "
                                        + fmtBytes(fDone) + "…");
                                refreshDownloadsPanel();
                            });
                        }
                    }
                }
                if (dl.total > 0 && done != dl.total)
                    throw new IllegalStateException(
                        "incomplete " + fmtBytes(done) + " / "
                            + fmtBytes(dl.total));
                final Uri fUri = uri;
                final long fDone = done;
                mainHandler.post(() -> {
                    dlFinish(dl, 1, fUri.toString(), fDone);
                    showDownloadPopout(fName,
                        "Selesai — ketuk untuk membuka (folder "
                            + downloadFolderName() + ")",
                        () -> openDownloadedFile(fUri, fMime, fName), 8000);
                });
            } catch (Throwable e) {
                if (uri != null) discardDownloadEntry(uri);
                mainHandler.post(() -> {
                    dlFail(dl, String.valueOf(e.getMessage()));
                    if (!dl.cancelled) showDownloadPopout(fName,
                        "Gagal. Coba lagi dari halaman.", null, 8000);
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }
    void attachDownloadListener(WebView view, Agent a) {
        view.setDownloadListener((url, ua, disposition, rawMime, len) -> {
            String guessed = safeFileName(
                URLUtil.guessFileName(url, disposition, rawMime));
            final String name = normalizeDownloadName(guessed, rawMime);
            final String mime = normalizeMime(name, rawMime);
            try {
                // PDF dibuka biasa: viewer native. Tapi
                // Content-Disposition attachment = unduhan
                // beneran, wajib tersimpan (jatuh ke jalur
                // simpan di bawah), bukan cuma cache viewer.
                boolean attachment = disposition != null
                    && disposition.toLowerCase(Locale.US)
                        .contains("attachment");
                // Tombol unduh panel preview yang lolos dari
                // tangkapan JS tetap unduhan beneran kalau niat
                // unduh baru tercatat (<15 dtk).
                boolean intent = System.currentTimeMillis()
                    - downloadBridge.downloadIntentAt < 15000;
                if (isPdfMime(mime) && !attachment && !intent) {
                    if (url.startsWith("http://")
                            || url.startsWith("https://")) {
                        openPdfUrl(url, ua, name, view.getUrl(), a);
                    } else if (url.startsWith("data:")) {
                        openPdfData(url, name);
                    } else if (url.startsWith("blob:")) {
                        startBlobDownload(view, url, name, mime,
                            a.name, false);
                    }
                    return;
                }
                if (url.startsWith("blob:")) {
                    startBlobDownload(view, url, name, mime, a.name);
                    return;
                }
                if (url.startsWith("data:")) {
                    startDataDownload(url, name, mime, a.name);
                    return;
                }
                if (!url.startsWith("http://")
                        && !url.startsWith("https://")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse(url)));
                    } catch (Throwable ignored) {
                        showDownloadPopout(name,
                            "Tautan ini tidak bisa diunduh.", null, 8000);
                    }
                    return;
                }
                if (!downloadTreeUri().isEmpty()) {
                    startHttpDownloadToFolder(url, ua, name, mime, len,
                        a, view.getUrl());
                    return;
                }
                DownloadManager.Request req =
                    new DownloadManager.Request(Uri.parse(url));
                if (mime != null && !mime.isEmpty()) req.setMimeType(mime);
                if (ua != null && !ua.isEmpty()) {
                    req.addRequestHeader("User-Agent", ua);
                }
                // Cookie sesi agent ini saja (folder sesi per proses),
                // supaya unduhan di balik login tidak jadi halaman
                // login. Cookie hanya dikirim ke host URL unduhan.
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null && !cookie.isEmpty()) {
                    req.addRequestHeader("Cookie", cookie);
                }
                String referer = view.getUrl();
                if (referer != null && (referer.startsWith("http://")
                        || referer.startsWith("https://"))) {
                    req.addRequestHeader("Referer", referer);
                }
                req.setTitle(name);
                req.setDescription("Dari " + a.name + " — Wanna");
                req.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, name);
                req.setNotificationVisibility(DownloadManager.Request
                    .VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setAllowedOverMetered(true);
                req.setAllowedOverRoaming(true);
                DownloadManager dm = (DownloadManager)
                    getSystemService(DOWNLOAD_SERVICE);
                if (dm == null) {
                    throw new IllegalStateException("no download manager");
                }
                long id = dm.enqueue(req);
                activeDownloads.put(id, new String[]{name, mime});
                Dl dl = dlRegister(name, a.name, mime, len);
                dl.dmId = id;
                showDownloadPopout(name, "Mengunduh…", null, 0);
                pollDownloadProgress(id, name);
            } catch (Throwable e) {
                showDownloadPopout(name,
                    "Gagal dimulai. Coba lagi dari halaman.", null, 8000);
            }
        });
    }


    // Pill persen zoom sesaat untuk halaman web agent biasa.
    // WebView.getScale() (deprecated) tidak memberi persen
    // absolut yang bisa dipercaya lintas viewport/densitas,
    // jadi persen dihitung RELATIF terhadap skala awal halaman
    // (ditangkap saat onPageFinished): 100% = skala awal
    // halaman itu, pinch memperbesar/memperkecil dari situ.
    // Di viewer PDF persennya eksak (zoom kanvas sendiri).
    void captureWebZoomBase(WebView w) {
        mainHandler.postDelayed(() -> {
            try {
                float sc = w.getScale();
                if (sc > 0) webZoomBaseScale = sc;
            } catch (Throwable ignored) { }
        }, 350);
    }
    void showWebZoomPill(WebView w) {
        if (pdfOverlay != null || rootLayout == null) return;
        float sc;
        try { sc = w.getScale(); } catch (Throwable e) { return; }
        if (sc <= 0) return;
        if (webZoomBaseScale <= 0) webZoomBaseScale = sc;
        int pct = Math.round(sc / webZoomBaseScale * 100f);
        if (webZoomPill == null) {
            webZoomPill = new TextView(this);
            webZoomPill.setTextColor(WHITE);
            webZoomPill.setGravity(Gravity.CENTER);
            styleText(webZoomPill, 14, true);
            webZoomPill.setBackground(panelDrawable());
            applyGlassBlur(webZoomPill);
            clipRounded(webZoomPill, radiusChipDp());
            webZoomPill.setPadding(dp(16), dp(8), dp(16), dp(8));
            webZoomPill.setClickable(false);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            lp.setMargins(0, 0, 0, dp(28));
            rootLayout.addView(webZoomPill, lp);
        }
        webZoomPill.setText(pct + "%");
        webZoomPill.setVisibility(View.VISIBLE);
        webZoomPill.bringToFront();
        if (webZoomHide != null) {
            mainHandler.removeCallbacks(webZoomHide);
        }
        webZoomHide = () -> {
            if (webZoomPill != null) {
                webZoomPill.setVisibility(View.GONE);
            }
        };
        mainHandler.postDelayed(webZoomHide, 1400);
    }
    void pollWebZoom(WebView w) {
        // Skala WebView berubah sesudah gestur diproses
        // renderer; poll singkat supaya pill mengikuti pinch
        // dan nilai akhir sesudah jari lepas.
        webZoomPolls = 0;
        Runnable tick = new Runnable() {
            @Override public void run() {
                showWebZoomPill(w);
                if (++webZoomPolls < 18) {
                    mainHandler.postDelayed(this, 90);
                }
            }
        };
        mainHandler.post(tick);
    }
    void attachWebZoomPill(WebView w) {
        // Tidak mengonsumsi sentuhan: pinch/pan tetap milik
        // WebView, listener ini cuma mengamati.
        w.setOnTouchListener((v, e) -> {
            int act = e.getActionMasked();
            if (e.getPointerCount() >= 2
                    && (act == MotionEvent.ACTION_POINTER_DOWN
                        || act == MotionEvent.ACTION_MOVE)) {
                if (act == MotionEvent.ACTION_POINTER_DOWN) {
                    pollWebZoom(w);
                } else {
                    showWebZoomPill(w);
                }
            }
            return false;
        });
    }

    void configureWebView(WebView w, Agent a) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        // Pinch zoom (2.13.14): PDF/pratinjau dokumen di tab agent
        // tidak bisa di-zoom karena built-in zoom controls default
        // mati dan viewport situs mengunci skala. Nyalakan zoom
        // bawaan WebView di semua tab (termasuk Muse), tombol +/-
        // di layar tetap disembunyikan.
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        // Matikan penggelapan paksa WebView (algorithmic darkening):
        // di MatePad mode gelap, halaman Muse ikut digelapkan tapi
        // ikon sidebar SVG gelap tidak terbalik, jadi hitam di atas
        // hitam. Tema gelap milik situs sendiri tetap jalan.
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            s.setAlgorithmicDarkeningAllowed(false);
        }
        boolean muse = a.isMuse();
        if (muse) {
            // Tab Muse (bawaan + preset kustom Muse) persis
            // pembanding: tiga setting di atas saja,
            // sisanya default WebView (multiple windows mati, UA
            // utuh, mixed content NEVER_ALLOW, cache default).
            // Cookie pihak ketiga dimatikan eksplisit untuk
            // membatalkan true dari 1.7/1.8; keadaan akhirnya sama
            // dengan default pembanding yang tidak pernah menyentuhnya
            // (iframe Space lintas origin terbukti tidak butuh itu).
            CookieManager.getInstance().setAcceptThirdPartyCookies(w, false);
            // Satu-satunya pengecualian keamanan yang dipertahankan:
            // file:// ditolak (default pembanding mengizinkan; tidak
            // berpengaruh ke iframe https Space).
            s.setAllowFileAccess(false);
            s.setAllowFileAccessFromFileURLs(false);
            s.setAllowUniversalAccessFromFileURLs(false);
        } else {
            // Agent non-Muse tetap butuh popup login OAuth.
            s.setSupportMultipleWindows(true);
            s.setJavaScriptCanOpenWindowsAutomatically(true);
            // Talk terbundel lokal dari android_asset: hanya tab
            // Talk yang boleh file access; universal tetap mati,
            // fetch Supabase lewat CORS * dari origin file.
            s.setAllowFileAccess(a.isTalk());
            s.setAllowFileAccessFromFileURLs(a.isTalk());
            s.setAllowUniversalAccessFromFileURLs(false);
            CookieManager.getInstance().setAcceptCookie(true);
            CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
            if (a.isWhatsapp()) {
                // WhatsApp Web menolak browser mobile (diarahkan ke
                // halaman unduh app); UA desktop Chrome membuatnya
                // menampilkan QR login seperti di laptop. Versi
                // dicek 2026-12-08: Chrome stable 158. Samakan
                // dengan Qt + Tauri.
                s.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/158.0.0.0 Safari/537.36");
                s.setMediaPlaybackRequiresUserGesture(false);
            }
        }
    }

    WebView createWebView(Agent a) {
        WebView w = new WebView(this);
        configureWebView(w, a);
        // Bridge notifikasi hanya di WebView utama ini; popup
        // login OAuth di bawah tidak dipasangi bridge.
        w.addJavascriptInterface(new NotifyBridge(), "WannaNotify");
        w.addJavascriptInterface(downloadBridge, "WannaDownload");
        w.addJavascriptInterface(new ClipboardBridge(a, w),
            "WannaClipboard");
        // Tanpa clearCache: pembanding tidak pernah membuang cache.

        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                if (shouldOpenExternal(a, req.getUrl())) {
                    openExternalUrl(req.getUrl());
                    return true;
                }
                // Pengecualian PDF saja, termasuk tab Muse:
                // perilaku Muse lain tetap persis pembanding,
                // tapi pembanding pun tidak bisa menampilkan PDF
                // (WebView tanpa renderer PDF), jadi navigasi
                // .pdf dari ketukan/frame utama dibuka di viewer
                // native. PDF tertanam otomatis (iframe tanpa
                // gestur) tidak dibajak.
                if (isPdfUrl(req.getUrl())
                        && "GET".equals(req.getMethod())
                        && (req.isForMainFrame()
                            || req.hasGesture())) {
                    openPdfUrl(req.getUrl().toString(),
                        view.getSettings().getUserAgentString(),
                        null, view.getUrl(), a);
                    return true;
                }
                // Tab Muse: perilaku default persis pembanding yang
                // tidak meng-override ini sama sekali (blob:/data:/
                // about: dibiarkan ditangani WebView sendiri).
                if (loadedIsMuse) return false;
                String scheme = req.getUrl().getScheme();
                // Unduhan Talk (2.13.47): halaman menandai niat
                // unduh lewat WannaDownload.markDownloadIntent()
                // lalu menavigasi ke blob:/data: — tanpa ini
                // WebView merender gambar/svg inline (bukan unduh)
                // atau ACTION_VIEW di bawah gagal diam-diam
                // (tidak ada app untuk blob:/data:). Cegat di
                // sini: jangan navigasi, alirkan lewat bridge
                // supaya halaman asal — yang memegang blob +
                // WannaDownload — tetap hidup untuk fetch.
                if (req.isForMainFrame()
                        && System.currentTimeMillis()
                            - downloadBridge.downloadIntentAt < 15000) {
                    String intentName =
                        downloadBridge.downloadIntentName;
                    if (intentName == null || intentName.isEmpty())
                        intentName = "unduhan";
                    if ("blob".equals(scheme)) {
                        startBlobDownload(view,
                            req.getUrl().toString(), intentName,
                            downloadBridge.downloadIntentMime, a.name);
                        return true;
                    }
                    if ("data".equals(scheme)) {
                        startDataDownload(req.getUrl().toString(),
                            intentName,
                            downloadBridge.downloadIntentMime, a.name);
                        return true;
                    }
                }
                // Tanpa niat unduh, blob: tetap bisa dirender
                // WebView (preview gambar/svg) — jangan lempar ke
                // ACTION_VIEW yang pasti gagal.
                if ("blob".equals(scheme)) return false;
                if ("http".equals(scheme) || "https".equals(scheme)) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, req.getUrl()));
                } catch (Exception ignored) { }
                return true;
            }
            @Override public void onPageFinished(WebView view, String url) {
                // Space design di muse.ai: zoom bawaan WebView
                // merebut cubit dan pan satu jari dari canvas
                // (2026-12-09 19:08). Di host muse.ai
                // sentuhan diserahkan ke halaman, canvas yang
                // mengatur pan/zoom sendiri.
                boolean museHost = url != null
                    && url.contains("muse.ai");
                view.getSettings().setSupportZoom(!museHost);
                view.getSettings().setBuiltInZoomControls(!museHost);
                if (museHost) {
                    // Preview PDF di dalam muse.ai tetap harus
                    // bisa pinch: watcher menyalakan zoom hanya
                    // selama panel preview kebuka.
                    try { view.evaluateJavascript(
                        PDF_PREVIEW_ZOOM_JS, null); }
                    catch (Throwable ignored) { }
                }
                syncNav();
                captureWebZoomBase(view);
                // WhatsApp: Enter di composer memang untuk kirim pesan,
                // jadi intercept baris-baru tidak dipasang di tab itu.
                if (!a.isWhatsapp()) {
                    try { view.evaluateJavascript(ENTER_NEWLINE_JS, null); }
                    catch (Throwable ignored) { }
                }
                try { view.evaluateJavascript(PAGE_BG_JS, null); }
                catch (Throwable ignored) { }
                try { view.evaluateJavascript(DOWNLOAD_CLICK_JS, null); }
                catch (Throwable ignored) { }
                // Clipboard: hanya host agent ini / Talk lokal.
                try {
                    boolean talkLocal = url != null
                        && url.startsWith("file:///android_asset/talk");
                    if (talkLocal || notifyHostAllowed(
                            agentIndexById(a.id), url)) {
                        view.evaluateJavascript(CLIPBOARD_JS, null);
                    }
                } catch (Throwable ignored) { }
                try {
                    int idx = loadedAgentIndex();
                    boolean talkLocal2 = url != null
                        && url.startsWith(
                            "file:///android_asset/talk");
                    if (talkLocal2 || notifyHostAllowed(idx, url)) {
                        view.evaluateJavascript(NOTIFY_JS, null);
                        // Avatar otomatis hanya dari halaman agent
                        // itu sendiri; Grup adalah panel Space akun
                        // Muse, bukan identitas agent, jadi dilewati.
                        Agent loaded = agentAt(idx);
                        if (loaded != null
                                && autoAvatarAllowed(loaded)) {
                            view.evaluateJavascript(
                                AUTO_AVATAR_JS, null);
                        }
                    }
                } catch (Throwable ignored) { }
            }
            @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                // Renderer WebView mati (memori penuh saat login/halaman
                // berat): tanpa ini seluruh proses app ikut crash.
                // Buang WebView rusak, buat ulang satu-satunya WebView
                // proses ini dan muat agent aktif.
                try {
                    if (webView == view) webView = null;
                    rootLayout.removeView(view);
                    view.destroy();
                } catch (Throwable ignored) { }
                Toast.makeText(MainActivity.this,
                    "Halaman " + a.name + " dimuat ulang.", Toast.LENGTH_SHORT).show();
                Agent cur = activeAgent();
                WebView fresh = createWebView(cur);
                webView = fresh;
                rootLayout.addView(fresh, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                loadedAgentId = cur.id;
                loadedDefUrl = effectiveUrl(cur);
                loadedIsMuse = cur.isMuse();
                fresh.loadUrl(loadedDefUrl);
                bringFabFront();
                return true;
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest req,
                    WebResourceError err) {
                recordWebError(a, req.isForMainFrame() ? "muat" : "subresource",
                    String.valueOf(req.getUrl()), err.getErrorCode());
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest req,
                    WebResourceResponse resp) {
                if (resp.getStatusCode() >= 400) recordWebError(a,
                    req.isForMainFrame() ? "http" : "http-subresource",
                    String.valueOf(req.getUrl()), resp.getStatusCode());
            }
            @Override public void onReceivedSslError(WebView view,
                    SslErrorHandler handler, SslError err) {
                recordWebError(a, "ssl", err.getUrl(), err.getPrimaryError());
                handler.cancel();
            }
            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
                syncNav();
                // Rute SPA berganti (mis. ganti akun tanpa muat
                // ulang): scan avatar lagi, dedupe di JS+native.
                try {
                    int idx = loadedAgentIndex();
                    Agent loaded = agentAt(idx);
                    if (loaded != null && autoAvatarAllowed(loaded)
                            && notifyHostAllowed(idx, url)) {
                        view.evaluateJavascript(
                            "if(window.__wannaAvatarScan)"
                            + "window.__wannaAvatarScan();", null);
                    }
                } catch (Throwable ignored) { }
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(final PermissionRequest req) {
                handleMediaPermissionRequest(req);
            }
            @Override public boolean onConsoleMessage(ConsoleMessage msg) {
                if (msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    recordWebError(a, "konsol", msg.sourceId(), msg.lineNumber());
                }
                return true;
            }
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb,
                    FileChooserParams params) {
                if (fileCallback != null) {
                    try { fileCallback.onReceiveValue(null); } catch (Throwable ignored) { }
                }
                fileCallback = cb;
                try {
                    Intent intent = params != null ? params.createIntent()
                        : new Intent(Intent.ACTION_GET_CONTENT).setType("*/*");
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(intent, FILE_CHOOSER);
                } catch (Throwable e) {
                    ValueCallback<Uri[]> c = fileCallback;
                    fileCallback = null;
                    if (c != null) { try { c.onReceiveValue(null); } catch (Throwable ignored) { } }
                    return true;
                }
                return true;
            }
            @Override public boolean onCreateWindow(WebView view, boolean dialog,
                    boolean userGesture, Message resultMsg) {
                // Popup login (mis. jendela OAuth) dibuka sebagai dialog WebView
                // dengan profil sesi yang sama, tetap di dalam app.
                WebView popup = new WebView(MainActivity.this);
                configureWebView(popup, a);
                popup.addJavascriptInterface(downloadBridge,
                    "WannaDownload");
                popup.addJavascriptInterface(
                    new ClipboardBridge(a, popup), "WannaClipboard");
                attachDownloadListener(popup, a);
                final boolean[] popupGone = new boolean[1];
                AlertDialog dlg = new AlertDialog.Builder(MainActivity.this)
                    .setView(popup)
                    .setNegativeButton("Tutup", null)
                    .create();
                dlg.setOnDismissListener(d -> {
                    flushCookies("popup-login-tutup");
                    if (!popupGone[0]) {
                        popupGone[0] = true;
                        try { popup.stopLoading(); popup.destroy(); } catch (Throwable ignored) { }
                    }
                });
                popup.setWebViewClient(new WebViewClient() {
                    boolean firstNav = true;
                    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                        // Tab baru (target=_blank) ke host lain +
                        // setting eksternal: lempar ke Chrome,
                        // popup login tetap di app.
                        if (firstNav) {
                            firstNav = false;
                            if (shouldOpenExternal(a, r.getUrl())) {
                                openExternalUrl(r.getUrl());
                                try { dlg.dismiss(); } catch (Throwable ignored) { }
                                return true;
                            }
                        }
                        if (isPdfUrl(r.getUrl())
                                && "GET".equals(r.getMethod())
                                && (r.isForMainFrame()
                                    || r.hasGesture())) {
                            openPdfUrl(r.getUrl().toString(),
                                v.getSettings()
                                    .getUserAgentString(),
                                null, v.getUrl(), a);
                            try { dlg.dismiss(); }
                            catch (Throwable ignored) { }
                            return true;
                        }
                        String scheme = r.getUrl().getScheme();
                        // Sama seperti WebView utama (2.13.47):
                        // blob:/data: + niat unduh -> alirkan
                        // lewat bridge; blob: tanpa niat -> render.
                        if (r.isForMainFrame()
                                && System.currentTimeMillis()
                                    - downloadBridge.downloadIntentAt
                                        < 15000) {
                            String intentName =
                                downloadBridge.downloadIntentName;
                            if (intentName == null
                                    || intentName.isEmpty())
                                intentName = "unduhan";
                            if ("blob".equals(scheme)) {
                                startBlobDownload(v,
                                    r.getUrl().toString(), intentName,
                                    downloadBridge.downloadIntentMime,
                                    a.name);
                                return true;
                            }
                            if ("data".equals(scheme)) {
                                startDataDownload(
                                    r.getUrl().toString(), intentName,
                                    downloadBridge.downloadIntentMime,
                                    a.name);
                                return true;
                            }
                        }
                        if ("blob".equals(scheme)) return false;
                        if ("http".equals(scheme) || "https".equals(scheme)) return false;
                        try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); }
                        catch (Exception ignored) { }
                        return true;
                    }
                    @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                        try { dlg.dismiss(); } catch (Throwable ignored) { }
                        return true;
                    }
                });
                popup.setWebChromeClient(new WebChromeClient() {
                    @Override public void onPermissionRequest(
                            final PermissionRequest req) {
                        handleMediaPermissionRequest(req);
                    }
                    @Override public void onCloseWindow(WebView v) {
                        flushCookies("popup-login-selesai");
                        try { dlg.dismiss(); } catch (Throwable ignored) { }
                        WebView cur = current();
                        if (cur != null) cur.reload();
                    }
                });
                try { dlg.show(); } catch (Throwable e) { return false; }
                styleDialogWindow(dlg);
                // Jendela login, bukan dropdown: sentuh luar tidak
                // boleh membatalkan OAuth di tengah jalan. Tutup
                // lewat tombol Tutup / Back.
                dlg.setCanceledOnTouchOutside(false);
                if (dlg.getWindow() != null) {
                    dlg.getWindow().setLayout(
                        (int) (getResources().getDisplayMetrics().widthPixels * 0.92),
                        (int) (getResources().getDisplayMetrics().heightPixels * 0.88));
                }
                if (resultMsg == null || !(resultMsg.obj instanceof WebView.WebViewTransport)) {
                    try { dlg.dismiss(); } catch (Throwable ignored) { }
                    return false;
                }
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popup);
                resultMsg.sendToTarget();
                return true;
            }
        });
        attachDownloadListener(w, a);
        attachWebZoomPill(w);
        // Tekan lama link: menu Buka di browser eksternal / Buka
        // di app / Salin link (padanan klik kanan di Windows).
        w.setOnLongClickListener(view -> {
            WebView.HitTestResult hit = w.getHitTestResult();
            if (hit == null) return false;
            int type = hit.getType();
            if (type != WebView.HitTestResult.SRC_ANCHOR_TYPE
                    && type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                    && type != WebView.HitTestResult.IMAGE_TYPE) {
                return false;
            }
            String extra = hit.getExtra();
            if (extra == null || !(extra.startsWith("http://")
                    || extra.startsWith("https://"))) return false;
            final Uri link = Uri.parse(extra);
            AlertDialog linkMenu = new AlertDialog.Builder(MainActivity.this)
                .setTitle(extra)
                .setItems(new CharSequence[]{
                    "Buka di browser eksternal", "Buka di app", "Salin link"},
                    (d, which) -> {
                        if (which == 0) openExternalUrl(link);
                        else if (which == 1) {
                            if (isPdfUrl(link)) {
                                openPdfUrl(extra, w.getSettings()
                                    .getUserAgentString(), null,
                                    w.getUrl(), a);
                            } else {
                                w.loadUrl(extra);
                            }
                        }
                        else {
                            android.content.ClipboardManager cm =
                                (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(
                                android.content.ClipData.newPlainText("link", extra));
                            Toast.makeText(MainActivity.this, "Link disalin.",
                                Toast.LENGTH_SHORT).show();
                        }
                    })
                .create();
            linkMenu.setCanceledOnTouchOutside(true);
            linkMenu.show();
            return true;
        });
        return w;
    }

    // Mic/kamera untuk panggilan & voice note semua agent
    // (Muse call, WhatsApp, Claude, ChatGPT, Gemini, kustom):
    // origin https (atau localhost) yang meminta dari halaman
    // agent aktif. Izin runtime Android diminta dulu dan request
    // halaman DITAHAN, lalu di-grant/deny persis request itu di
    // onRequestPermissionsResult, jadi panggilan langsung jalan
    // sesudah pengguna mengizinkan, tanpa "coba lagi". Resource
    // lain (MIDI dsb.) tidak pernah di-grant.
    void handleMediaPermissionRequest(final PermissionRequest req) {
        try {
            Uri origin = req.getOrigin();
            String scheme = origin == null ? "" : origin.getScheme();
            String host = origin == null ? "" : origin.getHost();
            boolean secure = "https".equals(scheme)
                || ("http".equals(scheme) && ("localhost".equals(host)
                    || "127.0.0.1".equals(host)));
            if (!secure) { req.deny(); return; }
            java.util.List<String> ask = new ArrayList<>();
            for (String r : req.getResources()) {
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)
                        && checkSelfPermission("android.permission.RECORD_AUDIO")
                            != android.content.pm.PackageManager.PERMISSION_GRANTED
                        && !ask.contains("android.permission.RECORD_AUDIO")) {
                    ask.add("android.permission.RECORD_AUDIO");
                } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)
                        && checkSelfPermission("android.permission.CAMERA")
                            != android.content.pm.PackageManager.PERMISSION_GRANTED
                        && !ask.contains("android.permission.CAMERA")) {
                    ask.add("android.permission.CAMERA");
                }
            }
            if (ask.isEmpty()) { grantMediaRequest(req); return; }
            if (pendingMediaRequest != null) {
                try { pendingMediaRequest.deny(); } catch (Throwable ignored) { }
            }
            pendingMediaRequest = req;
            requestPermissions(ask.toArray(new String[0]), MEDIA_PERM);
        } catch (Throwable e) {
            if (pendingMediaRequest == req) pendingMediaRequest = null;
            try { req.deny(); } catch (Throwable ignored) { }
        }
    }

    void grantMediaRequest(PermissionRequest req) {
        java.util.List<String> grant = new ArrayList<>();
        for (String r : req.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) {
                if (checkSelfPermission("android.permission.RECORD_AUDIO")
                        == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    grant.add(r);
                }
            } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) {
                if (checkSelfPermission("android.permission.CAMERA")
                        == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    grant.add(r);
                }
            } else if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(r)) {
                grant.add(r);
            }
        }
        if (grant.isEmpty()) req.deny();
        else req.grant(grant.toArray(new String[0]));
    }

    void syncNav() { }

    void showAgentPopup(View anchor) {
        refreshFabDot();
        ScrollView scroll = new ScrollView(this);
        styleScroll(scroll);
        // Potongan sudut di ScrollView (viewport panel), bukan
        // di daftar di dalamnya: daftar yang lebih tinggi dari
        // panel dulu terpotong kotak di tepi bawah viewport.
        // Panelnya jadi latar Dialog supaya bayangan
        // elevasi juga mengikuti sudut membulat.
        clipRounded(scroll, radiusPanelDp());
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(12), dp(12), dp(12), dp(12));

        final Dialog[] holder = new Dialog[1];
        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout headTexts = new LinearLayout(this);
        headTexts.setOrientation(LinearLayout.VERTICAL);
        TextView head = new TextView(this);
        head.setText("Agent");
        head.setTextColor(WHITE);
        styleText(head, 19, true);
        headTexts.addView(head);
        TextView headSub = new TextView(this);
        headSub.setText("Pilih ruang kerja");
        headSub.setTextColor(GREY);
        styleText(headSub, 12, false);
        headTexts.addView(headSub);
        headRow.addView(headTexts, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // Tombol + : tambah agent kustom (akun/AI tambahan).
        FrameLayout add = new FrameLayout(this);
        add.setBackground(buttonDrawable(true));
        clipRounded(add, radiusButtonDp());
        add.setContentDescription("Tambah agent kustom");
        add.setClickable(true);
        add.setFocusable(true);
        ImageView addIcon = iconView(R.drawable.ic_action_plus, onPrimary(), 24);
        addIcon.setLayoutParams(new FrameLayout.LayoutParams(
            dp(24), dp(24), Gravity.CENTER));
        add.addView(addIcon);
        add.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            showAddAgentForm();
        });
        headRow.addView(add, new LinearLayout.LayoutParams(dp(44), dp(44)));
        list.addView(headRow);

        // Baris agent: ketuk = buka, tahan-lepas = menu konteks
        // (Edit/Hapus), tahan-seret = urutkan (18:41).
        // Geser sebelum tahan terpicu tetap scroll daftar seperti
        // biasa; sesudah terpicu ScrollView tidak boleh merebut
        // sentuhan (requestDisallowInterceptTouchEvent).
        final List<Integer> indices = agentIndices();
        final List<View> rowViews = new ArrayList<>();
        final List<View> wrapViews = new ArrayList<>();
        final List<TextView> numViews = new ArrayList<>();
        final List<ImageView> gripViews = new ArrayList<>();
        final Handler dragHandler = new Handler(Looper.getMainLooper());
        for (int pos = 0; pos < indices.size(); pos++) {
            final int i = indices.get(pos);
            Agent a = agentAt(i);
            if (a == null) continue;
            boolean isActive = i == active;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(7), dp(8), dp(7));
            row.setMinimumHeight(dp(60));
            row.setBackground(new LayerDrawable(new android.graphics
                .drawable.Drawable[] {
                    shapeOf(panelFill(), 0, 0, radiusItemDp()),
                    rowDrawable(isActive)}));
            row.setClickable(true);
            row.setFocusable(true);
            row.setContentDescription(a.name + ". "
                + tr("Tahan untuk menu dan urutan.",
                    "Hold for menu and reorder."));
            // Indikator aksen baris aktif (Android Modern + kaku).
            if (isActive && (styleIndex() == 3 || styleIndex() == 0
                    || isNebula())) {
                View indicator = new View(this);
                indicator.setBackground(shapeOf(
                    isNebula() ? WHITE
                        : styleIndex() == 0 ? onAccent() : RED, 0, 0,
                        styleIndex() == 0 ? 0 : 999));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    dp(3), dp(36));
                ilp.setMargins(0, 0, dp(8), 0);
                row.addView(indicator, ilp);
            }
            row.addView(iconTile(a, isActive, hasUnread(a.id)));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, dp(8), 0);
            TextView name = new TextView(this);
            name.setText(a.name);
            name.setTextColor(isActive ? activeText() : WHITE);
            styleText(name, 16, true);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(name);
            String sub = !a.email.trim().isEmpty() ? a.email : a.role;
            if (!sub.trim().isEmpty()) {
                TextView role = new TextView(this);
                role.setText(sub);
                role.setTextColor(isActive
                    ? alphaOf(activeText(), 240) : GREY);
                styleText(role, 12, false);
                role.setMaxLines(1);
                role.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(role);
            }
            row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // Badge nomor urut; saat drag berganti ikon grip di
            // tempat yang sama, layout tidak bergeser.
            FrameLayout badgeBox = new FrameLayout(this);
            TextView num = new TextView(this);
            num.setText(String.valueOf(pos + 1));
            num.setTextColor(isActive ? activeText() : GREY);
            styleText(num, 12, true);
            num.setGravity(Gravity.CENTER);
            num.setBackground(badgeDrawable(isActive));
            badgeBox.addView(num, new FrameLayout.LayoutParams(
                dp(28), dp(28), Gravity.CENTER));
            ImageView grip = iconView(R.drawable.ic_action_grip,
                isActive ? activeText() : GREY, 24);
            grip.setVisibility(View.GONE);
            grip.setLayoutParams(new FrameLayout.LayoutParams(
                dp(24), dp(24), Gravity.CENTER));
            badgeBox.addView(grip);
            row.addView(badgeBox, new LinearLayout.LayoutParams(
                dp(28), dp(28)));
            numViews.add(num);
            gripViews.add(grip);

            final int idx = i;
            FrameLayout wrap = new FrameLayout(this);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout editBtn = contextMenuRow(
                R.drawable.ic_action_edit, tr("Edit", "Edit"),
                WHITE, true);
            editBtn.setOnClickListener(v -> {
                row.animate().translationX(0).setDuration(160)
                    .withEndAction(() ->
                        actions.setVisibility(View.INVISIBLE)).start();
                if (holder[0] != null) holder[0].dismiss();
                Agent aa = agentAt(idx);
                if (aa != null && aa.isCustom()) showEditAgentForm(idx);
                else showRenameForm(idx);
            });
            actions.addView(editBtn);
            boolean canDelete = indices.size() > 1;
            LinearLayout deleteBtn = contextMenuRow(
                R.drawable.ic_action_trash, tr("Hapus", "Delete"),
                canDelete ? accentInk() : GREY, canDelete);
            deleteBtn.setOnClickListener(v -> {
                if (!canDelete) {
                    Toast.makeText(this, tr(
                        "Minimal satu agent harus tersisa.",
                        "At least one agent must stay."),
                        Toast.LENGTH_SHORT).show();
                    return;
                }
                row.animate().translationX(0).setDuration(160)
                    .withEndAction(() ->
                        actions.setVisibility(View.INVISIBLE)).start();
                if (holder[0] != null) holder[0].dismiss();
                showDeleteConfirm(idx);
            });
            actions.addView(deleteBtn);
            actions.setVisibility(View.INVISIBLE);
            wrap.addView(actions, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
            wrap.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setOnClickListener(v -> {
                if (row.getTranslationX() < -dp(8)) {
                    row.animate().translationX(0).setDuration(160)
                        .withEndAction(() ->
                            actions.setVisibility(View.INVISIBLE))
                        .start();
                    return;
                }
                if (holder[0] != null) holder[0].dismiss();
                selectAgent(idx);
            });
            attachRowDrag(row, actions, idx, holder, scroll, list, indices,
                rowViews, wrapViews, numViews, gripViews, dragHandler);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, dp(pos == 0 ? 10 : 5), 0, 0);
            list.addView(wrap, rlp);
            rowViews.add(row);
            wrapViews.add(wrap);
        }
        TextView foot = new TextView(this);
        foot.setText(tr("Agent kustom ", "Custom agents ")
            + customCount() + "/" + CUSTOM_SLOTS);
        foot.setTextColor(GREY);
        styleText(foot, 12, false);
        foot.setPadding(dp(4), dp(12), dp(4), dp(2));
        list.addView(foot);

        LinearLayout footBtns = new LinearLayout(this);
        footBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout back = iconOnlyButton(R.drawable.ic_action_back,
            tr("Kembali", "Back"), false);
        back.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            WebView w = current();
            if (w != null && w.canGoBack()) w.goBack();
        });
        LinearLayout fwd = iconOnlyButton(R.drawable.ic_action_forward,
            tr("Maju", "Forward"), false);
        fwd.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            WebView w = current();
            if (w != null && w.canGoForward()) w.goForward();
        });
        LinearLayout reload = iconOnlyButton(R.drawable.ic_action_reload,
            tr("Muat ulang", "Reload"), false);
        reload.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            WebView w = current(); if (w != null) w.reload();
        });
        LinearLayout downloadsBtn = iconOnlyButton(
            R.drawable.ic_action_download, tr("Unduhan", "Downloads"), false);
        downloadsBtn.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            showDownloads();
        });
        LinearLayout settings = iconOnlyButton(
            R.drawable.ic_action_settings, tr("Pengaturan", "Settings"), false);
        settings.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            showSettings();
        });
        LinearLayout[] footArr = {back, fwd, reload, downloadsBtn, settings};
        for (int fi = 0; fi < footArr.length; fi++) {
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            flp.setMargins(fi == 0 ? 0 : dp(6), 0, 0, 0);
            footBtns.addView(footArr[fi], flp);
        }
        scroll.addView(list);
        // Footer ikon DIPAKU di bawah panel, bukan ikut scroll:
        // daftar 19 agent dulu menyembunyikan Pengaturan/Unduhan
        // di bawah lipatan sampai scroll mentok.
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        clipRounded(panel, radiusPanelDp());
        panel.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout footWrap = new LinearLayout(this);
        footWrap.setOrientation(LinearLayout.VERTICAL);
        footWrap.setPadding(dp(12), dp(6), dp(12), dp(12));
        footWrap.addView(footBtns);
        panel.addView(footWrap);
        int width = popupWidthPx(getResources().getDisplayMetrics().widthPixels);
        // Dengan agent kustom daftar bisa 19 baris: batasi tinggi
        // popup ke layar, sisanya digeser di ScrollView.
        int screenH = getResources().getDisplayMetrics().heightPixels;
        list.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = Math.min(list.getMeasuredHeight() + dp(66),
            screenH - dp(24));
        // Panel sebagai DIALOG, bukan PopupWindow (2.13.48,
        // 2026-12-15 17:55 WIB: "Glassnya kureng bagian belakangnya
        // z-index nggk ngeblur"). PopupWindow tidak punya Window,
        // jadi tidak ada API blur-behind yang bisa dipakai — jalur
        // refleksi View.setBackgroundBlurRadius di 2.13.47 ternyata
        // no-op di tabletnya. Dialog punya Window sendiri, jadi
        // Window.setBackgroundBlurRadius (API publik 31+, pola yang
        // sama dengan styleDialogWindow) memberi blur beneran di
        // balik panel. Isi panel + semua handler (klik, swipe,
        // drag-reorder, outside-dismiss) tidak berubah; yang
        // berubah hanya wadahnya.
        applyGlassBlur(panel);
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        // Popup membuka di bawah tombol, rata kiri dengan tombol.
        int maxX = Math.max(dp(8),
            getResources().getDisplayMetrics().widthPixels - width - dp(8));
        int x = Math.min(Math.max(dp(8), loc[0]), maxX);
        int maxY = Math.max(dp(8), screenH - height - dp(8));
        int y = Math.min(loc[1] + anchor.getHeight() + dp(8), maxY);
        lastPopupX = x; lastPopupY = y;
        lastPopupW = width; lastPopupH = height;
        Dialog dlg = new Dialog(this);
        dlg.setContentView(panel);
        dlg.setCanceledOnTouchOutside(true); // sentuh luar / Back nutup
        dlg.setCancelable(true);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(panelDrawable());
            clipRounded(w.getDecorView(), radiusPanelDp());
            if (isGlass()) applyGlassBlur(w);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = isGlass() ? 0.30f : 0.55f;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.width = width;
            lp.height = height;
            lp.x = x;
            lp.y = y;
            w.setAttributes(lp);
            w.setWindowAnimations(0); // animasi hanya animateInFrom
            w.getDecorView().setElevation(
                styleIndex() == 0 ? dp(8) : dp(16));
        }
        holder[0] = dlg;
        dlg.show();
        animateInFrom(panel, loc[0] + anchor.getWidth() / 2f - x,
            loc[1] + anchor.getHeight() / 2f - y);
    }

    // Gestur baris popout: ketuk buka, tahan-lepas menu konteks,
    // tahan-seret urutkan. Sentuhan ditangani manual supaya tiga
    // gestur itu + scroll daftar tidak saling rebut: gerak
    // sebelum tahan terpicu menyerahkan sentuhan ke ScrollView,
    // sesudah terpicu baris terangkat dan mengikuti jari, baris
    // lain bergeser memberi tempat (translation, tanpa reparent
    // di tengah sentuhan), lepas = urutan disimpan persisten.
    void attachRowDrag(final View row, final View actions,
            final int idx,
            final Dialog[] holder, final ScrollView scroll,
            final LinearLayout list, final List<Integer> indices,
            final List<View> rowViews, final List<View> wrapViews,
            final List<TextView> numViews,
            final List<ImageView> gripViews, final Handler handler) {
        final float[] downRawY = {0};
        final float[] downRawX = {0};
        final float[] startTx = {0};
        final boolean[] swiping = {false};
        final float[] dragDy = {0};
        final int[] startPos = {-1};
        final int[] curPos = {-1};
        final int[] origTops = new int[MAX_AGENTS];
        final int[] heights = new int[MAX_AGENTS];
        final boolean[] longPressed = {false};
        final boolean[] scrolling = {false};
        final Runnable[] autoScroll = new Runnable[1];
        final Runnable longPress = () -> {
            longPressed[0] = true;
            startPos[0] = indices.indexOf(idx);
            curPos[0] = startPos[0];
            // Top diukur dari WRAP di dalam list, BUKAN row di dalam
            // wrap (2026-12-15 17:55 WIB: dragging account
            // ngilangin akun yg lain). row.getTop() selalu ~0 karena
            // row mengisi wrap, jadi slotTops dulu ngaco: baris lain
            // terlempar ratusan dp ke bawah saat drag (kelihatan
            // "akun lain hilang") dan target drop cuma bisa 0 atau
            // terakhir. wrap.getTop() = posisi slot di list.
            for (int j = 0; j < wrapViews.size(); j++) {
                origTops[j] = wrapViews.get(j).getTop();
                heights[j] = wrapViews.get(j).getHeight();
            }
            android.view.ViewParent parent = row.getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true);
            }
            row.performHapticFeedback(
                android.view.HapticFeedbackConstants.LONG_PRESS);
            row.setElevation(dp(8));
            row.setScaleX(1.02f);
            row.setScaleY(1.02f);
            row.bringToFront();
            for (int j = 0; j < gripViews.size(); j++) {
                gripViews.get(j).setVisibility(View.VISIBLE);
                numViews.get(j).setVisibility(View.INVISIBLE);
            }
            autoScroll[0] = () -> {
                if (!longPressed[0]) return;
                int center = origTops[startPos[0]]
                    + heights[startPos[0]] / 2 + Math.round(dragDy[0]);
                int viewTop = scroll.getScrollY();
                int viewBottom = viewTop + scroll.getHeight();
                int step = 0;
                if (center < viewTop + dp(56)) step = -dp(7);
                else if (center > viewBottom - dp(56)) step = dp(7);
                if (step != 0) {
                    int before = scroll.getScrollY();
                    scroll.scrollBy(0, step);
                    int delta = scroll.getScrollY() - before;
                    if (delta != 0) {
                        dragDy[0] += delta;
                        applyRowDrag(row, indices, rowViews, origTops,
                            heights, startPos[0], curPos, dragDy[0]);
                    }
                }
                handler.postDelayed(autoScroll[0], 16);
            };
            handler.postDelayed(autoScroll[0], 16);
        };
        row.setOnTouchListener((view, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawY[0] = ev.getRawY();
                    downRawX[0] = ev.getRawX();
                    startTx[0] = row.getTranslationX();
                    swiping[0] = false;
                    dragDy[0] = 0;
                    longPressed[0] = false;
                    scrolling[0] = false;
                    // 500ms: ketuk biasa yang agak lambat jangan
                    // berubah jadi menu (bug lapor 04:53).
                    handler.postDelayed(longPress, 500);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dy = ev.getRawY() - downRawY[0];
                    float dx = ev.getRawX() - downRawX[0];
                    if (!longPressed[0] && !scrolling[0]
                            && (swiping[0] || (Math.abs(dx) > dp(16)
                                && Math.abs(dx) > Math.abs(dy) * 1.4f))) {
                        // Geser layer: buka Edit/Hapus di kanan.
                        swiping[0] = true;
                        actions.setVisibility(View.VISIBLE);
                        handler.removeCallbacks(longPress);
                        android.view.ViewParent parent = row.getParent();
                        if (parent != null) {
                            parent.requestDisallowInterceptTouchEvent(true);
                        }
                        float tx = Math.max(-dp(112),
                            Math.min(0, startTx[0] + dx));
                        row.setTranslationX(tx);
                        return true;
                    }
                    if (!longPressed[0]) {
                        if (Math.abs(dy) > dp(16)) {
                            // Scroll daftar, bukan tahan/drag.
                            // Ambang longgar: jari tablet bergeser
                            // sedikit saat ketuk tetap klik.
                            scrolling[0] = true;
                            handler.removeCallbacks(longPress);
                            android.view.ViewParent parent = row.getParent();
                            if (parent != null) {
                                parent.requestDisallowInterceptTouchEvent(
                                    false);
                            }
                            return false;
                        }
                        return true;
                    }
                    dragDy[0] = dy;
                    applyRowDrag(row, indices, rowViews, origTops,
                        heights, startPos[0], curPos, dragDy[0]);
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    handler.removeCallbacks(longPress);
                    if (autoScroll[0] != null) {
                        handler.removeCallbacks(autoScroll[0]);
                    }
                    if (swiping[0]) {
                        float target = row.getTranslationX() < -dp(56)
                            ? -dp(112) : 0;
                        row.animate().translationX(target)
                            .setDuration(160)
                            .withEndAction(() -> {
                                if (target == 0) actions.setVisibility(
                                    View.INVISIBLE);
                            }).start();
                        swiping[0] = false;
                        return true;
                    }
                    if (!longPressed[0]) {
                        if (!scrolling[0]) view.performClick();
                        return true;
                    }
                    boolean dragged = Math.abs(dragDy[0]) > dp(10)
                        || curPos[0] != startPos[0];
                    finishRowDrag(row, list, indices, rowViews,
                        wrapViews, numViews, gripViews, startPos[0],
                        curPos[0], dragged);
                    longPressed[0] = false;
                    return true;
                }
                case MotionEvent.ACTION_CANCEL: {
                    handler.removeCallbacks(longPress);
                    if (swiping[0]) {
                        float cancelTarget =
                            row.getTranslationX() < -dp(56)
                                ? -dp(112) : 0;
                        row.animate().translationX(cancelTarget)
                            .setDuration(160)
                            .withEndAction(() -> {
                                if (cancelTarget == 0) actions
                                    .setVisibility(View.INVISIBLE);
                            }).start();
                        swiping[0] = false;
                    }
                    if (autoScroll[0] != null) {
                        handler.removeCallbacks(autoScroll[0]);
                    }
                    if (longPressed[0]) {
                        finishRowDrag(row, list, indices, rowViews,
                            wrapViews, numViews, gripViews, startPos[0],
                            startPos[0], false);
                    }
                    longPressed[0] = false;
                    return true;
                }
                default:
                    return false;
            }
        });
    }
    // Posisi pratinjau drag: baris terangkat mengikuti jari,
    // baris lain bergeser ke slot barunya.
    void applyRowDrag(View row, List<Integer> indices,
            List<View> rowViews, int[] origTops, int[] heights,
            int startPos, int[] curPos, float dy) {
        int center = origTops[startPos] + heights[startPos] / 2
            + Math.round(dy);
        int target = 0;
        for (int j = 0; j < rowViews.size(); j++) {
            if (j == startPos) continue;
            int otherCenter = origTops[j] + heights[j] / 2;
            if (otherCenter < center) target++;
        }
        target = Math.max(0, Math.min(rowViews.size() - 1, target));
        curPos[0] = target;
        // Tinggi slot mengikuti baris yang menempatinya.
        int[] slotOf = new int[rowViews.size()];
        for (int j = 0; j < rowViews.size(); j++) {
            if (j == startPos) slotOf[j] = target;
            else if (startPos < target && j > startPos && j <= target) {
                slotOf[j] = j - 1;
            } else if (startPos > target && j >= target && j < startPos) {
                slotOf[j] = j + 1;
            } else slotOf[j] = j;
        }
        int[] slotTops = new int[rowViews.size()];
        int y = origTops[0];
        for (int s = 0; s < rowViews.size(); s++) {
            slotTops[s] = y;
            int occupant = startPos;
            for (int j = 0; j < rowViews.size(); j++) {
                if (slotOf[j] == s) occupant = j;
            }
            y += heights[occupant] + dp(5);
        }
        for (int j = 0; j < rowViews.size(); j++) {
            View other = rowViews.get(j);
            if (j == startPos) {
                other.setTranslationY(dy);
            } else {
                other.animate().translationY(
                    slotTops[slotOf[j]] - origTops[j])
                    .setDuration(140).start();
            }
        }
    }
    void finishRowDrag(View row, LinearLayout list,
            List<Integer> indices, List<View> rowViews,
            List<View> wrapViews,
            List<TextView> numViews, List<ImageView> gripViews,
            int startPos, int curPos, boolean dragged) {
        for (View other : rowViews) {
            other.animate().cancel();
            other.setTranslationY(0);
        }
        row.setElevation(0);
        row.setScaleX(1f);
        row.setScaleY(1f);
        for (int j = 0; j < gripViews.size(); j++) {
            gripViews.get(j).setVisibility(View.GONE);
            numViews.get(j).setVisibility(View.VISIBLE);
        }
        if (!dragged || startPos == curPos
                || startPos < 0 || curPos < 0) {
            return;
        }
        // Urutan baru: data, tampilan, nomor, lalu persisten.
        // Agent aktif tidak lompat: active indeksnya tetap,
        // yang berubah hanya posisi tampilnya.
        List<String> keys = new ArrayList<>();
        for (int id : indices) keys.add(String.valueOf(id));
        List<String> moved = rosterMove(keys, startPos, curPos);
        indices.clear();
        for (String k : moved) indices.add(parseIntSafe(k));
        View movedRow = rowViews.remove(startPos);
        rowViews.add(curPos, movedRow);
        View movedWrap = wrapViews.remove(startPos);
        wrapViews.add(curPos, movedWrap);
        TextView movedNum = numViews.remove(startPos);
        numViews.add(curPos, movedNum);
        ImageView movedGrip = gripViews.remove(startPos);
        gripViews.add(curPos, movedGrip);
        for (View r : wrapViews) list.removeView(r);
        for (int j = 0; j < wrapViews.size(); j++) {
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, dp(j == 0 ? 10 : 5), 0, 0);
            list.addView(wrapViews.get(j), 1 + j, rlp);
            numViews.get(j).setText(String.valueOf(j + 1));
        }
        saveVisibleOrder(indices);
    }
    // Menu konteks tahan-lepas: Edit + Hapus. Hapus agent kustom
    // = hapus beneran; bawaan/Talk = sembunyikan dari daftar
    // (sesi tetap, balik lewat +). Terakhir tersisa tidak bisa
    // dihapus supaya daftar tidak kosong total.
    void showAgentContextMenu(View anchorRow, final int idx,
            final Dialog[] holder, boolean canDelete) {
        Agent a = agentAt(idx);
        if (a == null) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setPadding(dp(6), dp(6), dp(6), dp(6));
        clipRounded(box, radiusPanelDp());
        final Dialog[] menuHolder = new Dialog[1];
        LinearLayout editRow = contextMenuRow(
            R.drawable.ic_action_edit, tr("Edit", "Edit"), WHITE, true);
        editRow.setOnClickListener(v -> {
            if (menuHolder[0] != null) menuHolder[0].dismiss();
            if (holder[0] != null) holder[0].dismiss();
            if (a.isCustom()) showEditAgentForm(idx);
            else showRenameForm(idx);
        });
        box.addView(editRow);
        LinearLayout deleteRow = contextMenuRow(
            R.drawable.ic_action_trash, tr("Hapus", "Delete"),
            canDelete ? accentInk() : GREY, canDelete);
        deleteRow.setOnClickListener(v -> {
            if (!canDelete) {
                Toast.makeText(this, tr(
                    "Minimal satu agent harus tersisa.",
                    "At least one agent must stay."),
                    Toast.LENGTH_SHORT).show();
                return;
            }
            if (menuHolder[0] != null) menuHolder[0].dismiss();
            if (holder[0] != null) holder[0].dismiss();
            showDeleteConfirm(idx);
        });
        box.addView(deleteRow);
        int width = dp(124);
        box.measure(
            View.MeasureSpec.makeMeasureSpec(width,
                View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0,
                View.MeasureSpec.UNSPECIFIED));
        int height = box.getMeasuredHeight();
        // Menu sebagai DIALOG juga (alasan yang sama dengan panel
        // agent di atas: PopupWindow tidak bisa blur-behind).
        // Catatan: saat ini tidak ada pemanggil showAgentContextMenu
        // (menu konteks digantikan aksi swipe Edit/Hapus di baris);
        // wadah tetap diubah supaya konsisten kalau dihidupkan lagi.
        applyGlassBlur(box);
        int[] loc = new int[2];
        anchorRow.getLocationOnScreen(loc);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int x = Math.min(Math.max(dp(8),
            loc[0] + anchorRow.getWidth() - width), screenW - width - dp(8));
        int y = loc[1] + anchorRow.getHeight() + dp(4);
        if (y + height > screenH - dp(8)) {
            y = Math.max(dp(8), loc[1] - height - dp(4));
        }
        Dialog menu = new Dialog(this);
        menu.setContentView(box);
        menu.setCanceledOnTouchOutside(true); // sentuh luar / Back nutup
        menu.setCancelable(true);
        Window mw = menu.getWindow();
        if (mw != null) {
            mw.setBackgroundDrawable(panelDrawable());
            clipRounded(mw.getDecorView(), radiusPanelDp());
            if (isGlass()) applyGlassBlur(mw);
            WindowManager.LayoutParams mlp = mw.getAttributes();
            mlp.dimAmount = isGlass() ? 0.30f : 0.55f;
            mlp.gravity = Gravity.TOP | Gravity.START;
            mlp.width = width;
            mlp.height = height;
            mlp.x = x;
            mlp.y = y;
            mw.setAttributes(mlp);
            mw.setWindowAnimations(0); // animasi hanya animateInFrom
            mw.getDecorView().setElevation(dp(16));
        }
        menuHolder[0] = menu;
        menu.show();
        animateInFrom(box, width - dp(24),
            y > loc[1] ? 0f : height);
    }
    // Ikon universal saja (pensil/tong sampah), label hanya
    // contentDescription (RP-57).
    LinearLayout contextMenuRow(int iconRes, String label,
            int color, boolean enabled) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setMinimumHeight(dp(48));
        row.setBackground(rowDrawable(false));
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(label);
        row.addView(iconView(iconRes, enabled ? color : GREY, 24));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            dp(56), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, 0);
        row.setLayoutParams(lp);
        if (enabled) pressable(row);
        return row;
    }
    // Sembunyikan agent bawaan/Talk dari daftar. Sesi login,
    // nama, keterangan, avatar tidak disentuh; balik lewat
    // tombol + (daftar "Agent bawaan" di form tambah).
    void hideAgent(int idx) {
        Agent a = agentAt(idx);
        if (a == null || a.isCustom()) return;
        List<Integer> visible = agentIndices();
        if (visible.size() <= 1) {
            Toast.makeText(this, tr(
                "Minimal satu agent harus tersisa.",
                "At least one agent must stay."),
                Toast.LENGTH_SHORT).show();
            return;
        }
        RosterState st = readRosterState(this);
        st.hidden.add(a.id);
        if (!writeRosterState(this, st)) {
            Toast.makeText(this, "Gagal menghapus, coba lagi.",
                Toast.LENGTH_SHORT).show();
            return;
        }
        refreshFabDot();
        Toast.makeText(this, tr(
            a.name + " dihapus dari daftar. Tambah lagi lewat +.",
            a.name + " removed from the list. Add it back with +."),
            Toast.LENGTH_LONG).show();
        if (idx == active) {
            List<Integer> rest = agentIndices();
            if (!rest.isEmpty()) selectAgent(rest.get(0));
        }
    }
    void unhideAgent(int idx) {
        Agent a = agentAt(idx);
        if (a == null) return;
        RosterState st = readRosterState(this);
        st.hidden.remove(a.id);
        writeRosterState(this, st);
        refreshFabDot();
        Toast.makeText(this, tr(
            a.name + " ditampilkan lagi.",
            a.name + " is back in the list."),
            Toast.LENGTH_SHORT).show();
    }

    // ---- Agent kustom (2.1.0): tambah / edit / hapus ----

    void showSlotLimitMessage() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        clipRounded(box, radiusPanelDp());
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        final AlertDialog[] holder = new AlertDialog[1];
        box.addView(dialogHead(R.drawable.ic_agent_custom,
            "Slot agent kustom penuh", "", holder));
        TextView msg = new TextView(this);
        msg.setText("Batas " + CUSTOM_SLOTS + " agent kustom sudah "
            + "tercapai. Hapus salah satu agent kustom dulu "
            + "(ketuk ikon pensil di daftar agent, lalu Hapus) sebelum "
            + "menambah yang baru.");
        msg.setTextColor(GREY);
        styleText(msg, 14, false);
        msg.setPadding(0, dp(12), 0, 0);
        box.addView(msg);
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setView(box)
            .setPositiveButton("Mengerti", null)
            .create();
        holder[0] = dialog;
        dialog.show();
        styleDialogWindow(dialog);
        anchorSettingsDialog(dialog);
    }

    void showAddAgentForm() {
        // Slot kustom penuh tetap boleh membuka form kalau ada
        // agent bawaan tersembunyi yang bisa ditampilkan lagi.
        if (customCount() >= CUSTOM_SLOTS
                && hiddenBuiltinIndices().isEmpty()) {
            showSlotLimitMessage();
            return;
        }
        showAgentForm(-1);
    }
    void showEditAgentForm(int idx) {
        if (agentAt(idx) == null) {
            Toast.makeText(this, "Agent itu sudah dihapus.",
                Toast.LENGTH_SHORT).show();
            return;
        }
        showAgentForm(idx);
    }

    // Ganti nama agent bawaan (2.7.0): hanya nama tampil yang
    // berubah, tersimpan di agent-names.txt. Proses, folder sesi,
    // URL, dan login tidak disentuh sama sekali.
    void showRenameForm(final int idx) {
        Agent existing = agentAt(idx);
        if (existing == null || existing.isCustom()) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        clipRounded(box, radiusPanelDp());
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        final AlertDialog[] holder = new AlertDialog[1];
        box.addView(dialogHead(agentIconRes(existing),
            tr("Edit agent", "Edit agent"), "", holder));
        box.addView(avatarSection(existing));
        box.addView(formLabel(tr("Nama agent", "Agent name")));
        final EditText nameField = formField(tr("Nama agent", "Agent name"));
        nameField.setText(existing.name);
        nameField.setSelection(nameField.getText().length());
        box.addView(nameField);
        box.addView(formLabel(tr("Email akun (opsional)", "Account email (optional)")));
        final EditText emailField = formField("nama@gmail.com");
        emailField.setInputType(android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        box.addView(emailField);
        box.addView(formLabel(tr("Keterangan (opsional)", "Note (optional)")));
        final EditText noteField = formField(
            tr("Kosongkan kalau tidak perlu", "Leave empty if not needed"));
        noteField.setText(existing.role);
        box.addView(noteField);
        emailField.setText(existing.email);
        TextView note = new TextView(this);
        note.setText(tr("Sesi login tidak berubah.",
            "Login session stays the same."));
        note.setTextColor(GREY);
        styleText(note, 13, false);
        note.setPadding(0, dp(12), 0, 0);
        box.addView(note);
        final TextView error = new TextView(this);
        error.setTextColor(accentInk());
        styleText(error, 13, true);
        error.setPadding(0, dp(10), 0, 0);
        error.setVisibility(View.GONE);
        box.addView(error);
        // Dibungkus scroll: landscape pendek form ini lebih
        // tinggi dari layar, tanpa scroll isinya terpotong.
        ScrollView renameScroll = new ScrollView(this);
        styleScroll(renameScroll);
        clipRounded(renameScroll, radiusPanelDp());
        renameScroll.addView(box);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setView(renameScroll)
            .setPositiveButton("Simpan", null)
            .setNegativeButton("Batal", null);
        if (readAgentNames(this).containsKey(existing.id)) {
            builder.setNeutralButton("Nama bawaan", (d, w) -> {
                if (writeAgentName(this, existing.id, null)) {
                    Toast.makeText(this, "Nama dikembalikan ke bawaan.",
                        Toast.LENGTH_SHORT).show();
                    refreshFabDot();
                }
            });
        }
        final AlertDialog dialog = builder.create();
        holder[0] = dialog;
        dialog.show();
        styleDialogWindow(dialog);
        anchorSettingsDialog(dialog);
        dialog.setOnDismissListener(d -> clearAvatarPreview(existing));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(v -> {
                String name = nameField.getText().toString().trim();
                if (name.isEmpty()) {
                    error.setText("Nama agent belum diisi.");
                    error.setVisibility(View.VISIBLE);
                    return;
                }
                if (name.length() > 40) {
                    error.setText("Nama agent maksimal 40 karakter.");
                    error.setVisibility(View.VISIBLE);
                    return;
                }
                if (writeAgentName(this, existing.id, name)
                        && writeAgentEmail(this, existing.id,
                            emailField.getText().toString())
                        && writeAgentNote(this, existing.id,
                            noteField.getText().toString())) {
                    Toast.makeText(this, "Agent " + name + " disimpan.",
                        Toast.LENGTH_SHORT).show();
                    refreshFabDot();
                    dialog.dismiss();
                } else {
                    error.setText("Gagal menyimpan, coba lagi.");
                    error.setVisibility(View.VISIBLE);
                }
            });
    }

    static String normalizeAgentUrl(String raw) {
        if (raw == null) return null;
        String u = raw.trim();
        if (u.isEmpty() || u.contains(" ")) return null;
        if (!u.contains("://")) u = "https://" + u;
        try {
            Uri uri = Uri.parse(u);
            String scheme = uri.getScheme() == null ? null
                : uri.getScheme().toLowerCase(Locale.US);
            String host = uri.getHost();
            if (!"https".equals(scheme) && !"http".equals(scheme)) return null;
            if (host == null || host.isEmpty()) return null;
            if (!host.contains(".") && !"localhost".equals(host)) return null;
            return uri.toString();
        } catch (Throwable e) {
            return null;
        }
    }

    TextView formLabel(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(WHITE);
        styleText(label, 14, true);
        label.setPadding(0, dp(16), 0, dp(6));
        return label;
    }
    EditText formField(String hint) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setHintTextColor(GREY);
        field.setTextColor(WHITE);
        styleText(field, 15, false);
        field.setSingleLine(true);
        field.setBackground(fieldDrawable());
        field.setPadding(dp(14), dp(11), dp(14), dp(11));
        field.setMinHeight(dp(48));
        return field;
    }
    // Kepala dialog: ubin ikon + judul + subjudul (+ tombol tutup).
    LinearLayout dialogHead(int iconRes, String title, String sub,
            final AlertDialog[] holder) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout tile = new FrameLayout(this);
        fillIconTile(tile, iconRes, false);
        row.addView(tile, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, dp(8), 0);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(WHITE);
        styleText(t, 19, true);
        texts.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView st = new TextView(this);
            st.setText(sub);
            st.setTextColor(GREY);
            styleText(st, 12, false);
            texts.addView(st);
        }
        row.addView(texts, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (holder != null) {
            FrameLayout close = new FrameLayout(this);
            close.setContentDescription("Tutup");
            close.setClickable(true);
            close.setFocusable(true);
            ImageView ci = iconView(R.drawable.ic_action_close, GREY, 24);
            ci.setLayoutParams(new FrameLayout.LayoutParams(
                dp(24), dp(24), Gravity.CENTER));
            close.addView(ci);
            close.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
            });
            row.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
        }
        return row;
    }

    // Form nama + preset layanan + URL. editIdx -1 = tambah baru.
    void showAgentForm(final int editIdx) {
        final boolean editing = isCustomIndex(editIdx);
        Agent existing = editing ? agentAt(editIdx) : null;
        if (editing && existing == null) return;

        ScrollView scroll = new ScrollView(this);
        styleScroll(scroll);
        clipRounded(scroll, radiusPanelDp());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        scroll.addView(box);

        final AlertDialog[] holder = new AlertDialog[1];
        box.addView(dialogHead(
            editing ? R.drawable.ic_action_edit
                : R.drawable.ic_agent_custom,
            editing ? tr("Edit agent", "Edit agent")
                : tr("Tambah akun", "Add account"), "", holder));

        // Agent bawaan/Talk yang dihapus dari daftar (long-press
        // Hapus) ditampilkan lagi dari sini, sesi loginnya utuh.
        if (!editing) {
            List<Integer> hiddenIdx = hiddenBuiltinIndices();
            if (!hiddenIdx.isEmpty()) {
                box.addView(formLabel(tr("Agent bawaan",
                    "Built-in agents")));
                for (final int hIdx : hiddenIdx) {
                    Agent ha = agentAt(hIdx);
                    if (ha == null) continue;
                    LinearLayout hRow = new LinearLayout(this);
                    hRow.setOrientation(LinearLayout.HORIZONTAL);
                    hRow.setGravity(Gravity.CENTER_VERTICAL);
                    hRow.setPadding(dp(8), dp(7), dp(8), dp(7));
                    hRow.setMinimumHeight(dp(60));
                    hRow.setBackground(rowDrawable(false));
                    hRow.setClickable(true);
                    hRow.setFocusable(true);
                    hRow.setContentDescription(tr(
                        "Tampilkan lagi ", "Show again ") + ha.name);
                    hRow.addView(iconTile(ha, false, false));
                    TextView hName = new TextView(this);
                    hName.setText(ha.name);
                    hName.setTextColor(WHITE);
                    styleText(hName, 16, true);
                    hName.setMaxLines(1);
                    hName.setEllipsize(TextUtils.TruncateAt.END);
                    hName.setPadding(dp(12), 0, dp(8), 0);
                    hRow.addView(hName, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    hRow.addView(iconView(R.drawable.ic_action_plus,
                        accentInk(), 24));
                    hRow.setOnClickListener(v -> {
                        unhideAgent(hIdx);
                        if (holder[0] != null) holder[0].dismiss();
                    });
                    LinearLayout.LayoutParams hlp =
                        new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    hlp.setMargins(0, dp(5), 0, 0);
                    box.addView(hRow, hlp);
                }
            }
        }

        box.addView(formLabel("Layanan"));
        // Chip preset berikon menggantikan Spinner; perilaku pilih
        // (isi URL + nama bila masih nama preset) sama persis.
        final int[] selectedPreset = {0};
        final LinearLayout[] chipViews = new LinearLayout[PRESETS.length];
        final EditText nameField = formField("Mis. Muse 2, Claude kerja");
        final EditText urlField = formField("https://…");
        urlField.setInputType(android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        final Runnable[] refreshChips = new Runnable[1];
        refreshChips[0] = () -> {
            for (int i = 0; i < PRESETS.length; i++) {
                LinearLayout chip = chipViews[i];
                if (chip == null) continue;
                boolean sel = i == selectedPreset[0];
                chip.setBackground(chipDrawable(sel));
                ImageView iv = (ImageView) chip.getChildAt(0);
                TextView tv = (TextView) chip.getChildAt(1);
                if (isBrandIcon(presetIconRes(PRESETS[i][0]))) {
                    iv.clearColorFilter();
                } else {
                    iv.setColorFilter(WHITE);
                }
                tv.setTextColor(WHITE);
            }
        };
        // Sempit (<380dp) chip 2 kolom: 3 kolom memotong label
        // Crosswalk/Perplexity/WhatsApp jadi elipsis.
        final int chipCols = getResources().getDisplayMetrics()
            .widthPixels / getResources().getDisplayMetrics().density
            < 380 ? 2 : 3;
        LinearLayout chipRow = null;
        for (int i = 0; i < PRESETS.length; i++) {
            if (i % chipCols == 0) {
                chipRow = new LinearLayout(this);
                chipRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                crlp.setMargins(0, i == 0 ? 0 : dp(8), 0, 0);
                box.addView(chipRow, crlp);
            }
            final int pos = i;
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(8), dp(10), dp(8), dp(10));
            chip.setMinimumHeight(dp(46));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setContentDescription(PRESETS[i][1]);
            chip.addView(iconView(presetIconRes(PRESETS[i][0]), WHITE, 20));
            TextView chipLabel = new TextView(this);
            chipLabel.setText("custom".equals(PRESETS[i][0])
                ? "Custom" : PRESETS[i][1]);
            chipLabel.setTextColor(WHITE);
            styleText(chipLabel, 13, true);
            chipLabel.setMaxLines(1);
            chipLabel.setEllipsize(TextUtils.TruncateAt.END);
            chipLabel.setPadding(dp(7), 0, 0, 0);
            chip.addView(chipLabel);
            chip.setOnClickListener(v -> {
                if (pos == selectedPreset[0]) return;
                String oldLabel = PRESETS[selectedPreset[0]][1];
                selectedPreset[0] = pos;
                refreshChips[0].run();
                if (!PRESETS[pos][2].isEmpty()) {
                    urlField.setText(PRESETS[pos][2]);
                }
                String name = nameField.getText().toString().trim();
                boolean nameIsPreset = name.isEmpty()
                    || name.equals(oldLabel);
                for (String[] p : PRESETS) {
                    if (name.equals(p[1])) nameIsPreset = true;
                }
                if (nameIsPreset && !"custom".equals(PRESETS[pos][0])) {
                    nameField.setText(PRESETS[pos][1]);
                }
            });
            chipViews[i] = chip;
            LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            chlp.setMargins(i % chipCols == 0 ? 0 : dp(8), 0, 0, 0);
            chipRow.addView(chip, chlp);
            if (i == PRESETS.length - 1
                    && PRESETS.length % chipCols != 0) {
                View spacer = new View(this);
                LinearLayout.LayoutParams splp =
                    new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                splp.setMargins(dp(8), 0, 0, 0);
                chipRow.addView(spacer, splp);
            }
        }

        if (editing) box.addView(avatarSection(existing));
        box.addView(formLabel(tr("Nama agent", "Agent name")));
        box.addView(nameField);
        box.addView(formLabel(tr("Email akun (opsional)", "Account email (optional)")));
        final EditText emailField = formField("nama@gmail.com");
        emailField.setInputType(android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        box.addView(emailField);
        box.addView(formLabel(tr("Keterangan (opsional)", "Note (optional)")));
        final EditText noteField = formField(
            tr("Kosongkan kalau tidak perlu", "Leave empty if not needed"));
        if (editing) noteField.setText(existing.role);
        if (editing) emailField.setText(existing.email);
        box.addView(noteField);
        box.addView(formLabel("URL"));
        box.addView(urlField);

        LinearLayout noteRow = new LinearLayout(this);
        noteRow.setOrientation(LinearLayout.HORIZONTAL);
        noteRow.setPadding(0, dp(16), 0, 0);
        noteRow.addView(iconView(R.drawable.ic_action_lock, accentInk(), 18));
        TextView note = new TextView(this);
        note.setText(editing
            ? tr("Sesi login tidak berubah.", "Login session stays the same.")
            : tr("Sesi login terpisah per agent.",
                "Separate login session per agent."));
        note.setTextColor(GREY);
        styleText(note, 13, false);
        note.setPadding(dp(9), 0, 0, 0);
        noteRow.addView(note, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(noteRow);

        final TextView error = new TextView(this);
        error.setTextColor(accentInk());
        styleText(error, 13, true);
        error.setPadding(0, dp(10), 0, 0);
        error.setVisibility(View.GONE);
        box.addView(error);

        int initialPreset = 0;
        if (editing) {
            nameField.setText(existing.name);
            urlField.setText(existing.url);
            for (int i = 0; i < PRESETS.length; i++) {
                if (PRESETS[i][0].equals(existing.preset)) initialPreset = i;
            }
        } else {
            nameField.setText(PRESETS[0][1]);
            urlField.setText(PRESETS[0][2]);
        }
        selectedPreset[0] = initialPreset;
        refreshChips[0].run();

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setView(scroll)
            .setPositiveButton(editing ? "Simpan" : "Tambah", null)
            .setNegativeButton("Batal", null);
        if (editing) {
            builder.setNeutralButton("Hapus", (d, w) ->
                showDeleteConfirm(editIdx));
        }
        final AlertDialog dialog = builder.create();
        holder[0] = dialog;
        dialog.show();
        styleDialogWindow(dialog);
        anchorSettingsDialog(dialog);
        if (editing) {
            dialog.setOnDismissListener(d -> clearAvatarPreview(existing));
        }
        // Validasi tanpa menutup form bila isian belum benar.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(v -> {
                String name = nameField.getText().toString().trim();
                String url = normalizeAgentUrl(
                    urlField.getText().toString());
                if (name.isEmpty()) {
                    error.setText("Nama agent belum diisi.");
                    error.setVisibility(View.VISIBLE);
                    return;
                }
                if (name.length() > 40) {
                    error.setText("Nama agent maksimal 40 karakter.");
                    error.setVisibility(View.VISIBLE);
                    return;
                }
                if (url == null) {
                    error.setText("URL belum benar. Contoh: "
                        + "https://claude.ai atau perplexity.ai");
                    error.setVisibility(View.VISIBLE);
                    return;
                }
                if (saveAgentForm(editIdx, name, url,
                        noteField.getText().toString(),
                        emailField.getText().toString())) dialog.dismiss();
                else {
                    error.setText("Gagal menyimpan, coba lagi.");
                    error.setVisibility(View.VISIBLE);
                }
            });
    }

    boolean saveAgentForm(int editIdx, String name, String url, String note,
            String email) {
        List<CustomDef> defs = readCustomDefs(this);
        String preset = presetKeyForUrl(url);
        if (isCustomIndex(editIdx)) {
            int slot = editIdx - FIRST_CUSTOM;
            CustomDef def = defs.get(slot);
            if (!def.present) {
                Toast.makeText(this, "Agent itu sudah dihapus.",
                    Toast.LENGTH_SHORT).show();
                return true;
            }
            def.name = name;
            def.url = url;
            def.preset = preset;
            if (!writeCustomDefs(this, defs)) return false;
            writeAgentNote(this, "custom" + slot + "-g" + def.gen, note);
            writeAgentEmail(this, "custom" + slot + "-g" + def.gen, email);
            Toast.makeText(this, "Agent " + name + " disimpan.",
                Toast.LENGTH_SHORT).show();
            // Agent yang sedang dibuka di proses ini: muat URL baru
            // bila berubah (sesi/login tetap sama).
            if (editIdx == active) selectAgent(editIdx);
            refreshFabDot();
            return true;
        }
        int free = -1;
        for (int s = 0; s < CUSTOM_SLOTS; s++) {
            if (!defs.get(s).present) { free = s; break; }
        }
        if (free < 0) {
            showSlotLimitMessage();
            return true;
        }
        CustomDef def = defs.get(free);
        def.gen = def.gen + 1;
        def.present = true;
        def.name = name;
        def.url = url;
        def.preset = preset;
        if (!writeCustomDefs(this, defs)) return false;
        writeAgentNote(this, "custom" + free + "-g" + def.gen, note);
        writeAgentEmail(this, "custom" + free + "-g" + def.gen, email);
        Toast.makeText(this, "Agent " + name + " ditambah.",
            Toast.LENGTH_SHORT).show();
        selectAgent(FIRST_CUSTOM + free);
        return true;
    }

    void showDeleteConfirm(final int idx) {
        Agent a = agentAt(idx);
        if (a == null) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        clipRounded(box, radiusPanelDp());
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        final AlertDialog[] holder = new AlertDialog[1];
        box.addView(dialogHead(R.drawable.ic_action_close,
            "Hapus " + a.name + "?", "", holder));
        TextView msg = new TextView(this);
        // Kustom: hapus beneran, sesi tidak dipakai lagi. Bawaan
        // (termasuk Talk): hanya disembunyikan dari daftar, sesi
        // login tetap, bisa ditambah lagi lewat tombol +.
        msg.setText(a.isCustom()
            ? tr("Sesi login agent ini tidak dipakai lagi.",
                "This agent's login session will no longer be used.")
            : tr("Dihapus dari daftar saja. Sesi login tidak "
                    + "dihapus, bisa ditambah lagi lewat tombol +.",
                "Removed from the list only. The login session "
                    + "stays, add it back with the + button."));
        msg.setTextColor(GREY);
        styleText(msg, 14, false);
        msg.setPadding(0, dp(12), 0, 0);
        box.addView(msg);
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setView(box)
            .setPositiveButton("Hapus", (d, w) -> {
                if (a.isCustom()) deleteAgent(idx);
                else hideAgent(idx);
            })
            .setNegativeButton("Batal", null)
            .create();
        holder[0] = dialog;
        dialog.show();
        styleDialogWindow(dialog);
        anchorSettingsDialog(dialog);
    }

    void deleteAgent(int idx) {
        Agent a = agentAt(idx);
        if (a == null || !a.isCustom()) return;
        List<CustomDef> defs = readCustomDefs(this);
        CustomDef def = defs.get(a.slot);
        def.present = false;
        if (!writeCustomDefs(this, defs)) {
            Toast.makeText(this, "Gagal menghapus, coba lagi.",
                Toast.LENGTH_SHORT).show();
            return;
        }
        setUnread(a.id, false);
        avatarCache.remove(a.id);
        try { avatarFile(a.id).delete(); } catch (Throwable ignored) { }
        try { autoAvatarFile(a.id).delete(); } catch (Throwable ignored) { }
        try { autoAvatarMetaFile(a.id).delete(); }
        catch (Throwable ignored) { }
        try { new File(notifyDir(), "titlecount-" + a.id).delete(); }
        catch (Throwable ignored) { }
        cancelSystemNotification(idx);
        // Buang kunci urutan agent ini supaya slot yang dipakai
        // ulang tidak mewarisi posisi agent lama.
        RosterState st = readRosterState(this);
        if (st.order.remove(a.id)) writeRosterState(this, st);
        refreshFabDot();
        Toast.makeText(this, "Agent " + a.name + " dihapus.",
            Toast.LENGTH_SHORT).show();
        if (idx == active) {
            // Sedang membuka agent yang dihapus: pindah ke agent
            // terlihat pertama dan tutup activity slot ini.
            leaving = true;
            List<Integer> rest = agentIndices();
            selectAgent(rest.isEmpty() ? 1 : rest.get(0));
            finish();
        }
    }

    // Diagnostik sesi tanpa menampilkan nilai/nama cookie: cukup jumlah
    // cookie untuk domain agent aktif, profil, dan flush terakhir.
    String sessionDiagnostic() {
        Agent a = activeAgent();
        int count = 0;
        try {
            String c = CookieManager.getInstance().getCookie(a.url);
            if (c != null && !c.trim().isEmpty()) count = c.split(";").length;
        } catch (Throwable ignored) { }
        long last = prefs != null ? prefs.getLong("lastFlush", 0) : 0;
        String when = last == 0 ? "belum pernah"
            : new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date(last));
        String why = prefs != null ? prefs.getString("lastFlushWhy", "-") : "-";
        return tr("Sesi ", "Session ") + a.name + " · " + a.profile
            + " · cookie " + count + " · "
            + tr("simpan ", "saved ") + when + " (" + why + ")";
    }

    // Gaya + warna + bahasa disimpan di files/ui-prefs.txt
    // ("gaya\twarna\tbahasa") supaya terbaca segar semua proses,
    // pola yang sama dengan talk-config.txt/agent-names.txt.
    // SharedPreferences ter-cache per proses: tema yang diganti
    // dari tab agent lain tidak terlihat proses Talk, jadi Talk
    // tidak pernah autosync. File belum ada = migrasi dari prefs
    // lama; picker menulis file + prefs (kompatibilitas).
    File uiPrefsFile() {
        return new File(getFilesDir(), "ui-prefs.txt");
    }
    void refreshUiPrefs() {
        String raw = readSmallFile(uiPrefsFile()).trim();
        if (raw.equals(uiPrefsRaw)) return;
        uiPrefsRaw = raw;
        int style = prefs != null ? prefs.getInt("themeStyle", 0) : 0;
        int theme = prefs != null ? prefs.getInt("theme", 0) : 0;
        String language = prefs != null
            ? prefs.getString("language", "id") : "id";
        if (!raw.isEmpty()) {
            String[] parts = raw.split("\t", -1);
            if (parts.length >= 3) {
                style = parseIntSafe(parts[0].trim());
                theme = parseIntSafe(parts[1].trim());
                language = parts[2].trim();
            }
        }
        uiStyleCache = style >= 0 && style < STYLE_NAMES.length ? style : 0;
        uiThemeCache = theme >= 0 && theme < THEME_NAMES.length ? theme : 0;
        uiLangCache = "en".equals(language) ? "en" : "id";
    }
    void saveUiPrefs(int style, int theme, String language) {
        writeSmallFile(uiPrefsFile(),
            style + "\t" + theme + "\t" + language);
        if (prefs != null) prefs.edit()
            .putInt("themeStyle", style)
            .putInt("theme", theme)
            .putString("language", language)
            .apply();
        uiPrefsRaw = null;
        refreshUiPrefs();
    }
    int themeIndex() {
        refreshUiPrefs();
        return uiThemeCache;
    }
    int styleIndex() {
        refreshUiPrefs();
        return uiStyleCache;
    }
    // Bahasa UI app + Talk: "id" default, "en" pilihan di
    // Pengaturan > Bahasa. Talk menerima lewat fragment lang=.
    String lang() {
        refreshUiPrefs();
        return uiLangCache;
    }
    String tr(String id, String en) { return "en".equals(lang()) ? en : id; }

    void applyTheme() {
        int i = themeIndex();
        int[] t = THEMES[i];
        if (t == null) {
            boolean night = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            t = THEMES[night ? 0 : 1];
        }
        BLACK = Color.rgb((t[0] >> 16) & 255, (t[0] >> 8) & 255, t[0] & 255);
        RED = Color.rgb((t[1] >> 16) & 255, (t[1] >> 8) & 255, t[1] & 255);
        WHITE = Color.rgb((t[2] >> 16) & 255, (t[2] >> 8) & 255, t[2] & 255);
        GREY = Color.rgb((t[3] >> 16) & 255, (t[3] >> 8) & 255, t[3] & 255);
        DARK = Color.rgb((t[4] >> 16) & 255, (t[4] >> 8) & 255, t[4] & 255);
        // Teks redup harus tetap >=4.5 di panel gaya aktif:
        // Nebula x tema terang panelnya pastel gelap, GREY bawaan
        // tema terang cuma kontras 2,6-3,2. Geser ke warna teks
        // secukupnya; gaya/tema lain sudah lolos, tidak berubah.
        for (int step = 0; step < 10; step++) {
            int worst = panelFill();
            if (isNebula() && contrastOf(GREY, nebulaTo())
                    < contrastOf(GREY, worst)) worst = nebulaTo();
            if (contrastOf(GREY, worst) >= 4.5) break;
            GREY = blendOf(GREY, WHITE, 0.18f);
        }
        if (rootLayout != null) rootLayout.setBackgroundColor(isMuse() ? museBg() : BLACK);
        styleFabBackground();
        refreshFabDot();
    }

    // ---- Sistem gaya tema (2.5.0) ----
    // 0 Wanna Talk: RIGID radius 0 semua permukaan, aksen solid, bold.
    // 1 Rounded: radius besar/pill, sans-serif-medium.
    // 2 Glass: panel translusen + blur-behind bawaan Android
    //   (API 31+; panel View lewat refleksi — method-nya bukan
    //   API publik di SDK ini — dialog lewat Window publik;
    //   di bawah API 31 tint translusen saja), radius ekstra,
    //   heading sans-serif-light, aksen translusen.
    // 3 Android Modern: permukaan tonal Material ekspresif, radius
    //   28/20, teks sedikit lebih besar, indikator aksen di baris aktif.
    // 4 Nebula (2.11.0): bahasa visual ruang Talk — panel gradien
    //   dalam ungu->teal, kartu kaca radius 26/20 border putih
    //   tipis, aksi utama pill putih teks gelap, judul seksi
    //   kapital tracking lebar. Gradien dicampur warna latar tema
    //   terpilih, jadi Nebula tetap bisa dipasangkan warna apa pun
    //   (tema terang -> gradien pastel, teks gelap tetap terbaca).
    // 5 Muse (2.13.45): bahasa visual app Muse — panel flat tanpa
    //   blur/gradien, radius 12, ikon garis tipis 1.5 round cap,
    //   aksen biru (#0088ff terang / #4b93ff gelap), logo W tetap
    //   merah. Terang/gelap mengikuti warna terpilih (luminansi
    //   BLACK), jadi Muse tetap bisa dipasangkan warna apa pun.
    // Semua warna tetap dari tema warna terpilih (BLACK/RED/WHITE/
    // GREY/DARK) kecuali Nebula (gradien) dan Muse (biru + latar
    // flat); gaya x warna bebas dikombinasikan.
    static int alphaOf(int c, int a) {
        return Color.argb(a, Color.red(c), Color.green(c), Color.blue(c));
    }
    static int blendOf(int a, int b, float t) {
        return Color.rgb(
            Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t),
            Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
            Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }
    // Token bersama popout native + Talk (ACC preview 2026-12-08):
    // satu tabel radius panel/item/tombol/chip/tile per gaya,
    // angka sama persis dengan --radius* di talk/styles.css.
    // Kontrol utama 44dp, header/aksi 36dp, tile 44dp, avatar
    // Talk 34px; tipografi 19 judul/16 nama/15 body/12,5 meta/
    // 12 sub; spacing pad 12, gap 8, rapat 6.
    int radiusPanelDp() { int[] r = {0, 20, 24, 28, 26, 12}; return r[styleIndex()]; }
    int radiusItemDp() { int[] r = {0, 14, 18, 20, 20, 12}; return r[styleIndex()]; }
    int radiusButtonDp() { int[] r = {0, 12, 14, 999, 999, 12}; return r[styleIndex()]; }
    int radiusChipDp() { int[] r = {0, 999, 999, 999, 999, 999}; return r[styleIndex()]; }
    int radiusTileDp() { int[] r = {0, 14, 18, 20, 20, 12}; return r[styleIndex()]; }
    // Lebar popout (2026-12-08 21:53: 480 kelebaran):
    // sempit = layar-margin maks 400, tablet portrait 400,
    // landscape (>=840dp) 420 sama dengan overlay Qt.
    int popupWidthPx(int screenWpx) {
        float density = getResources().getDisplayMetrics().density;
        int target = screenWpx / density >= 840 ? 420 : 400;
        return Math.min(dp(target), screenWpx - dp(16));
    }
    boolean isGlass() { return styleIndex() == 2; }
    boolean isNebula() { return styleIndex() == 4; }
    boolean isMuse() { return styleIndex() == 5; }
    // Token gaya Muse (spek REKAP-TEMA-MUSE.md, capture DESIGN.md
    // muse.ai Des 2026): terang/gelap mengikuti luminansi latar
    // warna terpilih (pola nebulaMix), jadi Muse + warna apa pun
    // tetap jalan. Font Optimistic tidak ada di Android — pakai
    // sans sistem (sama seperti mock spek). Logo W tetap RED,
    // jadi aksen biru ini token terpisah, bukan pengganti RED.
    boolean museIsLight() {
        double lum = 0.299 * Color.red(BLACK)
            + 0.587 * Color.green(BLACK) + 0.114 * Color.blue(BLACK);
        return lum > 128;
    }
    int museBg() {
        return museIsLight() ? Color.rgb(0xFC, 0xFC, 0xFC)
            : Color.rgb(0x18, 0x18, 0x19);
    }
    int museSurface() {
        return museIsLight() ? Color.rgb(0xFF, 0xFF, 0xFF)
            : Color.rgb(0x17, 0x17, 0x1A);
    }
    int museAccent() {
        return museIsLight() ? Color.rgb(0x00, 0x88, 0xFF)
            : Color.rgb(0x4B, 0x93, 0xFF);
    }
    // Hairline pemisah panel Muse: outline-variant di terang,
    // putih tipis di gelap ("hampir flat dipisah hairline").
    int museHairline() {
        return museIsLight() ? Color.rgb(0xD1, 0xD3, 0xD5)
            : alphaOf(WHITE, 90);
    }
    // Teks di atas aksen biru Muse: gelap menang di terang
    // (#0088ff) maupun gelap (#4b93ff) — sama dengan on-primary
    // #111111 di capture.
    int museOnAccent() {
        double lum = relLum(museAccent());
        double withWhite = 1.05 / (lum + 0.05);
        double withDark = (lum + 0.05) / 0.05;
        return withDark > withWhite
            ? Color.rgb(0x1A, 0x1A, 0x1A) : Color.WHITE;
    }
    // Isian aksen Muse (paralel accentFill): biru digeser menjauhi
    // warna teksnya.
    int museAccentFill() {
        return blendOf(museAccent(),
            museOnAccent() == Color.WHITE ? Color.BLACK : Color.WHITE,
            0.14f);
    }
    // Ujung gradien Nebula: ungu dalam -> teal, dicampur latar
    // tema (BLACK) supaya pasangan warna terang/gelap dua-duanya
    // menjaga kontras teks tema (WHITE).
    float nebulaMix() {
        // Latar tema terang: campuran lebih tipis jadi pastel,
        // supaya teks gelap tema tetap terbaca di atas gradien.
        double lum = 0.299 * Color.red(BLACK)
            + 0.587 * Color.green(BLACK) + 0.114 * Color.blue(BLACK);
        return lum > 128 ? 0.38f : 0.72f;
    }
    int nebulaFrom() {
        return blendOf(BLACK, Color.rgb(0x3B, 0x1D, 0x6E), nebulaMix());
    }
    int nebulaTo() {
        return blendOf(BLACK, Color.rgb(0x0B, 0x4F, 0x4A), nebulaMix());
    }
    GradientDrawable nebulaDrawable(int radiusDp) {
        GradientDrawable g = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{nebulaFrom(), nebulaTo()});
        g.setCornerRadius(dp(Math.min(radiusDp, 999)));
        g.setStroke(dp(1), alphaOf(WHITE, 70));
        return g;
    }
    // Teks/ikon di atas aksi utama: Nebula pill putih teks gelap,
    // gaya lain mengikuti aksen tema.
    int onPrimary() {
        return isNebula() ? Color.rgb(0x14, 0x14, 0x14) : onAccent();
    }

    Typeface headingFace() {
        switch (styleIndex()) {
            case 1: return Typeface.create("sans-serif-medium", Typeface.BOLD);
            case 2: return Typeface.create("sans-serif-light", Typeface.BOLD);
            case 4: return Typeface.create("sans-serif-medium", Typeface.BOLD);
            default: return Typeface.DEFAULT_BOLD;
        }
    }
    Typeface bodyFace() {
        switch (styleIndex()) {
            case 1: return Typeface.create("sans-serif-medium", Typeface.NORMAL);
            case 2: return Typeface.create("sans-serif-light", Typeface.NORMAL);
            default: return Typeface.DEFAULT;
        }
    }
    void styleText(TextView tv, float size, boolean heading) {
        tv.setTextSize(size + (styleIndex() == 3 ? 1 : 0)
            + (isGlass() && heading ? 1 : 0));
        tv.setTypeface(heading ? headingFace() : bodyFace());
    }

    GradientDrawable shapeOf(int fill, int stroke, int strokeDp, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(Math.min(radiusDp, 999)));
        if (strokeDp > 0) g.setStroke(dp(strokeDp), stroke);
        return g;
    }
    // Potong isi + anak view mengikuti sudut membulat panel di
    // semua gaya. Tanpa ini ScrollView/dialog/pop-out memotong
    // isinya kotak di tepi viewport walau latarnya membulat.
    void clipRounded(View v, int radiusDp) {
        final int radius = dp(Math.min(radiusDp, 999));
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                    radius);
            }
        });
    }
    // Glass asli (2.13.47): blur-behind bawaan Android.
    // FAKTA SDK: View.setBackgroundBlurRadius TIDAK ADA di
    // android.jar API 34 ini (bukan API publik) — javap +
    // stubs-src dicek 2026-12-15, yang ada cuma
    // Window.setBackgroundBlurRadius. Jadi blur panel View
    // dipanggil lewat REFLEKSI: kalau framework device punya
    // method itu, panel dapat blur-behind beneran; kalau tidak,
    // tidak terjadi apa-apa (panel tetap translusen, tanpa
    // crash — hidden-API yang diblokir runtime juga jatuhnya
    // no-op, bukan crash). Tanpa ini, panel View TIDAK BISA
    // dapat blur-behind: RenderEffect mem-blur isi view
    // sendiri, bukan latarnya. Radius 20dp. Di API <31 atau
    // gaya non-Glass: tidak berubah apa-apa. Blur ikut outline
    // membulat (clipRounded) dan ikut scroll WebView — compositor
    // yang mengerjakan, tanpa frame tambahan.
    // Larangan blur Qt/WebEngine (glitch checkerboard 2026-12-08)
    // TIDAK berlaku di Android: ini compositor sistem.
    static java.lang.reflect.Method sBgBlurMethod;
    static boolean sBgBlurProbed;
    void applyGlassBlur(View v) {
        if (v == null || !isGlass()) return;
        if (android.os.Build.VERSION.SDK_INT < 31) return;
        try {
            if (!sBgBlurProbed) {
                sBgBlurProbed = true;
                try {
                    sBgBlurMethod = View.class.getMethod(
                            "setBackgroundBlurRadius", int.class);
                } catch (Throwable ignored) { }
            }
            if (sBgBlurMethod != null)
                sBgBlurMethod.invoke(v, dp(20));
        } catch (Throwable ignored) { }
    }
    // Dialog (jendela sendiri): blur-behind lewat Window API
    // PUBLIK — Window.setBackgroundBlurRadius (API 31+). Ini
    // jalur yang DIJAMIN: latar jendela dialog translusen
    // (panelDrawable Glass), jadi konten activity di baliknya
    // tampil blur. BUKAN setBlurBehindRadius: method itu tidak
    // ada di android.jar API 34 ini (dicek 2026-12-15).
    void applyGlassBlur(Window w) {
        if (w == null || !isGlass()) return;
        if (android.os.Build.VERSION.SDK_INT < 31) return;
        try { w.setBackgroundBlurRadius(dp(20)); }
        catch (Throwable ignored) { }
    }
    int panelFill() {
        switch (styleIndex()) {
            case 5: return museBg();
            case 4: return nebulaFrom();
            // Glass BENAR (2.13.47): isi translusen (alpha 175)
            // supaya blur-behind kelihatan. Larangan blur Qt/
            // WebEngine (glitch checkerboard 2026-12-08) TIDAK
            // berlaku di Android: blur-behind ini compositor
            // sistem (View.setBackgroundBlurRadius, API 31+),
            // bukan WebEngine. Di API <31 blur mati, panel
            // tetap translusen (tint saja, tanpa blur).
            case 2: return alphaOf(blendOf(BLACK, DARK, 0.55f), 175);
            case 3: return blendOf(BLACK, RED, 0.07f);
            case 1: return blendOf(BLACK, DARK, 0.55f);
            default: return BLACK;
        }
    }
    GradientDrawable panelDrawable() {
        if (isNebula()) return nebulaDrawable(radiusPanelDp());
        int stroke = isMuse() ? museHairline()
            : isGlass() ? alphaOf(WHITE, 90) : alphaOf(GREY, 80);
        return shapeOf(panelFill(), stroke, 1, radiusPanelDp());
    }
    int surfaceFill() {
        switch (styleIndex()) {
            case 5: return museSurface();
            case 4: return alphaOf(WHITE, 20);
            case 2: return blendOf(DARK, BLACK, 0.12f);
            case 3: return blendOf(DARK, RED, 0.14f);
            default: return DARK;
        }
    }
    GradientDrawable surfaceDrawable() {
        return shapeOf(surfaceFill(), alphaOf(GREY, 60), 1, radiusItemDp());
    }
    // Teks/ikon di atas aksen solid: putih, kecuali aksen terang
    // (kuning/abu) yang lebih terbaca dengan teks gelap.
    static double relLum(int c) {
        double[] ch = {Color.red(c) / 255.0, Color.green(c) / 255.0,
            Color.blue(c) / 255.0};
        for (int i = 0; i < 3; i++) {
            ch[i] = ch[i] <= 0.03928 ? ch[i] / 12.92
                : Math.pow((ch[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * ch[0] + 0.7152 * ch[1] + 0.0722 * ch[2];
    }
    int onAccent() {
        // Pilih hitam/putih yang kontrasnya lebih tinggi di atas
        // aksen (ambang luminansi lama bikin teks putih di aksen
        // Samudra/Pink/Abu/Hutan cuma kontras 2,3-3,3).
        // Muse: teks dihitung di atas aksen biru, bukan RED
        // (Logo W tetap RED — token biru terpisah).
        double lum = relLum(isMuse() ? museAccent() : RED);
        double withWhite = 1.05 / (lum + 0.05);
        double withDark = (lum + 0.05) / 0.05;
        return withDark > withWhite
            ? Color.rgb(0x1A, 0x1A, 0x1A) : Color.WHITE;
    }
    // Aksen sebagai tinta (teks/ikon/garis) di atas latar tema:
    // aksen terang di tema terang (Kuning 1,85) dicampur ke warna
    // teks supaya terbaca; aksen sebagai isian tetap RED apa adanya.
    static double contrastOf(int a, int b) {
        double la = relLum(a), lb = relLum(b);
        return (Math.max(la, lb) + 0.05)
            / (Math.min(la, lb) + 0.05);
    }
    int accentInk() {
        // Diukur terhadap panel gaya aktif (bukan latar mentah):
        // Nebula x terang aksen mentah cuma 2,1 di panel pastel.
        // Digeser ke warna teks (putih di tema gelap, gelap di
        // tema terang) sampai >=3,2; isian aksen tetap RED.
        int ink = isMuse() ? museAccent() : RED;
        for (int step = 0; step < 12; step++) {
            int worst = panelFill();
            if (isNebula() && contrastOf(ink, nebulaTo())
                    < contrastOf(ink, worst)) worst = nebulaTo();
            if (contrastOf(ink, worst) >= 3.2) break;
            ink = blendOf(ink, WHITE, 0.16f);
        }
        return ink;
    }
    // Isian aksen yang memikul teks onAccent: digeser menjauhi
    // warna teksnya. Glass lama mencampur aksen ke latar tema,
    // di tema terang itu memucatkan isian (teks putih 3,9) dan
    // sub-baris aktif 12sp jatuh ke 3,2-3,6 di semua gaya solid.
    int accentFill() {
        if (isMuse()) return museAccentFill();
        return blendOf(RED,
            onAccent() == Color.WHITE ? Color.BLACK : Color.WHITE,
            0.14f);
    }
    int activeFill() {
        switch (styleIndex()) {
            case 4: return alphaOf(WHITE, 36);
            case 3: return blendOf(DARK, RED, 0.38f);
            default: return accentFill();
        }
    }
    int activeText() {
        return styleIndex() == 3 || isNebula() ? WHITE : onAccent();
    }
    GradientDrawable rowDrawable(boolean active) {
        if (active) {
            boolean glassy = isGlass() || isNebula();
            return shapeOf(activeFill(),
                isMuse() ? museHairline()
                    : glassy ? alphaOf(WHITE, 110) : alphaOf(RED, 0),
                isMuse() || glassy ? 1 : 0, radiusItemDp());
        }
        // Kartu baris ala account switcher: permukaan selalu ada
        // supaya nama/keterangan kontras di tema terang/gelap.
        int fill = isMuse() ? museSurface()
            : isNebula() ? alphaOf(WHITE, 12)
            : isGlass() ? alphaOf(WHITE, 16)
            : alphaOf(DARK, 150);
        return shapeOf(fill, alphaOf(GREY, 45), 1, radiusItemDp());
    }
    GradientDrawable buttonDrawable(boolean primary) {
        if (primary) {
            // Nebula: pill putih sebagai aksi utama.
            if (isNebula()) return shapeOf(Color.WHITE,
                alphaOf(WHITE, 90), 1, radiusButtonDp());
            int fill = accentFill();
            return shapeOf(fill, alphaOf(WHITE, isGlass() ? 90 : 0),
                isGlass() ? 1 : 0, radiusButtonDp());
        }
        return shapeOf(surfaceFill(), alphaOf(GREY, 70), 1, radiusButtonDp());
    }
    GradientDrawable fieldDrawable() {
        int fill = isNebula() ? alphaOf(WHITE, 14)
            : isGlass() ? blendOf(BLACK, DARK, 0.35f) : surfaceFill();
        return shapeOf(fill, alphaOf(GREY, 110), 1, radiusItemDp());
    }
    GradientDrawable tileDrawable(boolean active) {
        // Latar ubin selalu netral (permukaan tema) supaya warna
        // merek/avatar apa adanya; aktif ditandai garis aksen.
        int fill = isNebula() ? alphaOf(WHITE, 20)
            : isGlass() ? alphaOf(WHITE, 22) : surfaceFill();
        return shapeOf(fill, active ? accentInk() : alphaOf(GREY, 110),
            active ? 2 : 1, radiusTileDp());
    }
    GradientDrawable chipDrawable(boolean selected) {
        // Chip terpilih: permukaan netral + garis aksen, bukan
        // aksen solid, supaya ikon merek berwarna tetap terbaca.
        if (selected) return shapeOf(surfaceFill(), accentInk(), 2,
            radiusChipDp());
        return shapeOf(surfaceFill(), alphaOf(GREY, 80), 1, radiusChipDp());
    }
    GradientDrawable badgeDrawable(boolean active) {
        return shapeOf(Color.TRANSPARENT,
            alphaOf(active ? activeText() : GREY, 170), 1,
            radiusChipDp());
    }

    // Ikon merek layanan membawa warna mereknya sendiri dan
    // tidak diwarnai ulang tema; ikon aksi/generik tetap tint.
    // Aset merek resmi dari icon-library (raster 512px dari file
    // resmi layanan; Muse m gelombang biru tile putih 512px dari
    // kandidat 400px ACC 2026-12-07).
    // ChatGPT resmi adaptif (hitam di terang, putih di gelap):
    // varian dipilih dari luminansi permukaan tema aplikasi.
    int chatgptIconRes() {
        double lum = 0.299 * Color.red(DARK)
            + 0.587 * Color.green(DARK)
            + 0.114 * Color.blue(DARK);
        return lum < 128 ? R.drawable.ic_agent_chatgpt_dark
            : R.drawable.ic_agent_chatgpt;
    }
    boolean isBrandIcon(int res) {
        // Talk = ikon app sendiri (B resmi), tanpa tint tema.
        return res == R.drawable.ic_agent_talk
            || res == R.drawable.ic_agent_muse
            || res == R.drawable.ic_agent_claude
            || res == R.drawable.ic_agent_chatgpt
            || res == R.drawable.ic_agent_chatgpt_dark
            || res == R.drawable.ic_agent_gemini
            || res == R.drawable.ic_agent_whatsapp
            || res == R.drawable.ic_agent_crosswalk
            || res == R.drawable.ic_agent_perplexity
            || res == R.drawable.ic_agent_grok;
    }
    // Tile brand FULL-BLEED (koreksi 2026-12-08 18:31:
    // "dibuat full biar nggk kehatam kotak kepotong"): latar
    // resmi brand memenuhi seluruh tile, radius tile memotong
    // rapi, tidak ada kotak kecil di dalam kotak tema. Artwork
    // yang memang tile penuh (Talk B merah, Muse, Grok,
    // Perplexity, WhatsApp) tampil 100%; glyph transparan
    // (knot ChatGPT, spark Gemini, bintang Claude, bar
    // Crosswalk) 72% di atas latar brand-nya, rata semua agent.
    int brandTileFill(int res) {
        if (res == R.drawable.ic_agent_talk) return Color.rgb(0xE5,0x09,0x14);
        if (res == R.drawable.ic_agent_claude) return Color.rgb(0xF0,0xEE,0xE6);
        if (res == R.drawable.ic_agent_chatgpt
                || res == R.drawable.ic_agent_chatgpt_dark
                || res == R.drawable.ic_agent_grok
                || res == R.drawable.ic_agent_perplexity) return Color.BLACK;
        return Color.WHITE; // gemini/crosswalk/muse/whatsapp
    }
    boolean brandFullArtwork(int res) {
        return res == R.drawable.ic_agent_talk
            || res == R.drawable.ic_agent_muse
            || res == R.drawable.ic_agent_grok
            || res == R.drawable.ic_agent_perplexity
            || res == R.drawable.ic_agent_whatsapp;
    }
    // Isi tile 44dp dengan ikon brand full-bleed / ikon aksi biasa.
    void fillIconTile(FrameLayout tile, int res, boolean active) {
        if (isBrandIcon(res)) {
            // ChatGPT selalu knot putih di hitam (ikon app resmi),
            // tidak ikut terang/gelap tema.
            int use = (res == R.drawable.ic_agent_chatgpt
                    || res == R.drawable.ic_agent_chatgpt_dark)
                ? R.drawable.ic_agent_chatgpt_dark : res;
            tile.setBackground(shapeOf(brandTileFill(use),
                active ? accentInk() : 0, active ? 2 : 0, radiusTileDp()));
            int size = brandFullArtwork(use) ? 44 : 32;
            ImageView iv = iconView(use, WHITE, size);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                dp(size), dp(size), Gravity.CENTER));
            tile.addView(iv);
        } else {
            tile.setBackground(tileDrawable(active));
            ImageView iv = iconView(res, WHITE, 24);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                dp(24), dp(24), Gravity.CENTER));
            tile.addView(iv);
        }
        clipRounded(tile, radiusTileDp());
    }
    // ---- Library ikon per gaya (batch 2.13.45) ----
    // Tiap gaya punya treatment ikon sendiri (spek REKAP-TEMA-MUSE.md):
    // Wanna Talk tajam (square/miter, stroke 2), Rounded Lucide stroke 2
    // round, Glass 1.75 round, Nebula + Muse tipis 1.5 round.
    // Modern: spek minta Material Symbols — path-nya TIDAK ada di
    // codebase (cuma Lucide + Phosphor), jadi Modern tetap Lucide
    // stroke 2 round seperti Rounded; butuh keputusan aset terpisah.
    // Varian *_sq/_s175/_s15 digenerate dari path Lucide resmi yang
    // sudah ada (hanya atribut stroke/cap/join yang diubah, pathData
    // tidak disentuh) — bukan glyph gambar tangan baru. Ikon merek
    // (brand) tidak masuk tabel, jadi lolos apa adanya.
    // {dasar, Wanna Talk tajam, Glass 1.75, tipis 1.5}
    static final int[][] ICON_STYLE_VARIANTS = {
        {R.drawable.ic_action_bell, R.drawable.ic_action_bell_sq, R.drawable.ic_action_bell_s175, R.drawable.ic_action_bell_s15},
        {R.drawable.ic_action_book, R.drawable.ic_action_book_sq, R.drawable.ic_action_book_s175, R.drawable.ic_action_book_s15},
        {R.drawable.ic_action_check, R.drawable.ic_action_check_sq, R.drawable.ic_action_check_s175, R.drawable.ic_action_check_s15},
        {R.drawable.ic_action_close, R.drawable.ic_action_close_sq, R.drawable.ic_action_close_s175, R.drawable.ic_action_close_s15},
        {R.drawable.ic_action_download, R.drawable.ic_action_download_sq, R.drawable.ic_action_download_s175, R.drawable.ic_action_download_s15},
        {R.drawable.ic_action_edit, R.drawable.ic_action_edit_sq, R.drawable.ic_action_edit_s175, R.drawable.ic_action_edit_s15},
        {R.drawable.ic_action_external, R.drawable.ic_action_external_sq, R.drawable.ic_action_external_s175, R.drawable.ic_action_external_s15},
        {R.drawable.ic_action_eye, R.drawable.ic_action_eye_sq, R.drawable.ic_action_eye_s175, R.drawable.ic_action_eye_s15},
        {R.drawable.ic_action_eye_off, R.drawable.ic_action_eye_off_sq, R.drawable.ic_action_eye_off_s175, R.drawable.ic_action_eye_off_s15},
        {R.drawable.ic_action_folder, R.drawable.ic_action_folder_sq, R.drawable.ic_action_folder_s175, R.drawable.ic_action_folder_s15},
        {R.drawable.ic_action_grid, R.drawable.ic_action_grid_sq, R.drawable.ic_action_grid_s175, R.drawable.ic_action_grid_s15},
        {R.drawable.ic_action_language, R.drawable.ic_action_language_sq, R.drawable.ic_action_language_s175, R.drawable.ic_action_language_s15},
        {R.drawable.ic_action_lock, R.drawable.ic_action_lock_sq, R.drawable.ic_action_lock_s175, R.drawable.ic_action_lock_s15},
        {R.drawable.ic_action_maximize, R.drawable.ic_action_maximize_sq, R.drawable.ic_action_maximize_s175, R.drawable.ic_action_maximize_s15},
        {R.drawable.ic_action_minus, R.drawable.ic_action_minus_sq, R.drawable.ic_action_minus_s175, R.drawable.ic_action_minus_s15},
        {R.drawable.ic_action_palette, R.drawable.ic_action_palette_sq, R.drawable.ic_action_palette_s175, R.drawable.ic_action_palette_s15},
        {R.drawable.ic_action_plus, R.drawable.ic_action_plus_sq, R.drawable.ic_action_plus_s175, R.drawable.ic_action_plus_s15},
        {R.drawable.ic_action_trash, R.drawable.ic_action_trash_sq, R.drawable.ic_action_trash_s175, R.drawable.ic_action_trash_s15},
        {R.drawable.ic_action_update, R.drawable.ic_action_update_sq, R.drawable.ic_action_update_s175, R.drawable.ic_action_update_s15},
        {R.drawable.ic_agent_custom, R.drawable.ic_agent_custom_sq, R.drawable.ic_agent_custom_s175, R.drawable.ic_agent_custom_s15},
        {R.drawable.ic_agent_grup, R.drawable.ic_agent_grup_sq, R.drawable.ic_agent_grup_s175, R.drawable.ic_agent_grup_s15},
    };
    int iconRes(int base) {
        int s = styleIndex();
        int col = s == 0 ? 1 : s == 2 ? 2 : (s == 4 || s == 5) ? 3 : 0;
        if (col == 0) return base;
        for (int[] row : ICON_STYLE_VARIANTS) {
            if (row[0] == base) return row[col];
        }
        return base;
    }
    ImageView iconView(int res, int tint, int sizeDp) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes(res));
        if (!isBrandIcon(res)) iv.setColorFilter(tint);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }
    // Ubin ikon 44dp seperti preview; titik belum-dibaca di pojok ubin.
    // Dot di luar ubin (2026-12-15 17:56 WIB: badge di APK
    // masih ke-clip). Dot JANGAN jadi anak ubin: ubin di-clip ke
    // outline bersudut (clipRounded, radius 12-20dp di semua tema
    // kecuali Wanna Talk), jadi dot di sudutnya kepotong — geometri yang
    // sama dengan kegagalan 1.0.42/1.0.43 di Talk web, yang di sana
    // diperbaiki 1.0.44 dengan memindah dot ke luar ubin. Di sini
    // dot jadi anak wrapper (tanpa clip) dan menumpang di sudut
    // ubin, jadi lingkaran penuh selalu kelihatan.
    void addUnreadDot(FrameLayout parent) {
        View dot = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(RED);
        d.setStroke(dp(2), BLACK);
        dot.setBackground(d);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
            dp(11), dp(11), Gravity.TOP | Gravity.END);
        dlp.setMargins(0, -dp(3), -dp(3), 0);
        parent.addView(dot, dlp);
    }
    // Bungkus ubin 44dp + dot di luarnya; wrapper tidak meng-clip
    // anaknya supaya dot boleh keluar 3dp melewati sudut ubin.
    FrameLayout wrapTile(FrameLayout tile, boolean unread) {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setClipChildren(false);
        tile.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));
        wrap.addView(tile);
        if (unread) addUnreadDot(wrap);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        return wrap;
    }
    FrameLayout iconTile(int res, boolean active, boolean unread) {
        FrameLayout tile = new FrameLayout(this);
        fillIconTile(tile, res, active);
        return wrapTile(tile, unread);
    }
    // Ubin agent: avatar kustom memenuhi ubin bila ada, selain
    // itu ikon merek/generik bawaan agent itu.
    FrameLayout iconTile(Agent a, boolean active, boolean unread) {
        Bitmap av = avatarBitmap(a);
        if (av == null) return iconTile(agentIconRes(a), active, unread);
        FrameLayout tile = new FrameLayout(this);
        // Satu bentuk tile (2026-12-09 01:23): avatar
        // manual full-bleed radius tile gaya, bukan lingkaran
        // di dalam kotak; tanpa latar tile di belakangnya.
        clipRounded(tile, radiusTileDp());
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(av);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));
        tile.addView(iv);
        return wrapTile(tile, unread);
    }

    // ---- Avatar per agent (manual 2.9.0, otomatis 2.10.0) ----
    // Manual: files/avatars/<id>.png. Otomatis dari halaman agent
    // itu sendiri: files/avatars/<id>-auto.png + <id>-auto.meta
    // (peringkat sumber + hash URL, URL-nya sendiri tidak disimpan
    // karena bisa memuat token). Manual selalu menimpa otomatis;
    // menghapus manual jatuh kembali ke otomatis, lalu ikon merek.
    // Folder internal yang sama untuk semua proses, pola yang sama
    // dengan nama/definisi kustom. Id agent kustom memuat
    // generasi slot (custom<slot>-g<gen>), jadi slot yang dipakai
    // ulang tidak mewarisi avatar agent lama. Agent bawaan
    // termasuk Muse bawaan (wanna) memakai id-nya sendiri.
    // Avatar hanya tampilan: sesi/roster/nama tidak disentuh.
    File avatarDir() {
        File d = new File(getFilesDir(), "avatars");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    String avatarKey(String agentId) {
        return agentId == null ? ""
            : agentId.replaceAll("[^A-Za-z0-9_-]", "_");
    }
    File avatarFile(String agentId) {
        return new File(avatarDir(), avatarKey(agentId) + ".png");
    }
    File autoAvatarFile(String agentId) {
        return new File(avatarDir(), avatarKey(agentId) + "-auto.png");
    }
    File autoAvatarMetaFile(String agentId) {
        return new File(avatarDir(), avatarKey(agentId) + "-auto.meta");
    }
    boolean hasManualAvatar(String agentId) {
        return avatarFile(agentId).isFile();
    }
    // Agent berbrand (bawaan Claude/ChatGPT/Crosswalk/Gemini/
    // WhatsApp/Talk + preset kustom berbrand) SELALU memakai
    // drawable brand-nya: avatar otomatis dari halaman tidak
    // boleh menimpanya (ChatGPT pernah tampil logo geometris
    // mirip HeyGen, Gemini wordmark penuh kecil, dari og:image/
    // favicon halaman). Pengecualian hanya avatar MANUAL pilihan
    // pengguna. Muse ikut berbrand (2026-12-09 01:23:
    // avatar profil lingkaran di tile kotak = dobel bentuk;
    // tile brand Muse full-bleed satu bentuk, auto-avatar lama
    // dibersihkan purgeLockedAutoAvatar). Avatar otomatis hanya
    // agent kustom tanpa brand.
    boolean autoAvatarAllowed(Agent a) {
        if (a == null || "grup".equals(a.id) || a.isTalk()) return false;
        if (a.isCustom()) {
            return a.preset == null || a.preset.isEmpty()
                || "custom".equals(a.preset);
        }
        return false;
    }
    // File auto-avatar lama agent berbrand dibersihkan supaya
    // sesudah update ikonnya langsung benar tanpa hapus data.
    void purgeLockedAutoAvatar(Agent a) {
        if (a == null || autoAvatarAllowed(a)) return;
        try { autoAvatarFile(a.id).delete(); } catch (Throwable ignored) { }
        try { autoAvatarMetaFile(a.id).delete(); } catch (Throwable ignored) { }
        avatarCache.remove(a.id);
    }
    // Satu pintu tampilan avatar (ubin daftar, pop-out, ikon besar
    // notifikasi sistem, tombol melayang, preview dialog):
    // manual bila ada, selain itu otomatis, selain itu null
    // (pemanggil jatuh ke ikon merek/generik).
    Bitmap avatarBitmap(Agent a) {
        if (a == null) return null;
        File manual = avatarFile(a.id);
        if (!manual.isFile() && !autoAvatarAllowed(a)) {
            purgeLockedAutoAvatar(a);
            return null;
        }
        File f = manual.isFile() ? manual : autoAvatarFile(a.id);
        if (!f.isFile()) {
            avatarCache.remove(a.id);
            return null;
        }
        String path = f.getAbsolutePath();
        long mtime = f.lastModified(), len = f.length();
        Object[] c = avatarCache.get(a.id);
        if (c != null && path.equals(c[0])
                && (Long) c[1] == mtime && (Long) c[2] == len) {
            return (Bitmap) c[3];
        }
        Bitmap b = null;
        try {
            // Decode dibatasi 256px: file avatar yang terganti
            // besar tidak masuk cache ukuran penuh.
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight)
                    / (sample * 2) >= 256) sample *= 2;
            opts.inSampleSize = sample;
            b = BitmapFactory.decodeFile(path, opts);
        } catch (Throwable ignored) { }
        if (b != null) {
            avatarCache.put(a.id, new Object[]{path, mtime, len, b});
        } else {
            avatarCache.remove(a.id);
        }
        return b;
    }
    // Tombol melayang: HANYA avatar manual agent aktif yang
    // mengganti ikon bawaan. Avatar otomatis hanya daftar/
    // pop-out (deteksi bisa salah ambil ikon generik mis. jam).
    Bitmap manualAvatarBitmap(Agent a) {
        if (a == null || !avatarFile(a.id).isFile()) return null;
        return avatarBitmap(a);
    }
    boolean autoPurgeDone;
    void purgeAutoAvatarsOnce() {
        if (autoPurgeDone) return;
        autoPurgeDone = true;
        try {
            File marker = new File(avatarDir(), "auto-epoch-1");
            if (marker.isFile()) return;
            File[] kids = avatarDir().listFiles();
            if (kids != null) for (File f : kids) {
                String n = f.getName();
                if (n.endsWith("-auto.png") || n.endsWith("-auto.meta")) f.delete();
            }
            avatarCache.clear();
            writeSmallFile(marker, "1");
        } catch (Throwable ignored) { }
    }
    void refreshFabAvatar() {
        if (agentFab == null) return;
        purgeAutoAvatarsOnce();
        Bitmap av = null;
        try { av = manualAvatarBitmap(activeAgent()); }
        catch (Throwable ignored) { }
        if (av != null) {
            agentFab.setImageBitmap(av);
            agentFab.setScaleType(ImageView.ScaleType.CENTER_CROP);
            agentFab.setPadding(0, 0, 0, 0);
            agentFab.clearColorFilter();
            clipRounded(agentFab, radiusTileDp());
        } else {
            // Huruf B saja (glyph transparan), tanpa kotak/
            // background/sudut di gaya mana pun. Tint HANYA
            // hitam/putih dari luminansi latar halaman:
            // terang -> hitam, gelap/merah/ungu -> putih.
            // Padding 3dp di tombol 48dp = glyph 42dp, sama
            // persis di semua tema/latar.
            agentFab.setImageResource(R.drawable.ic_floating_button);
            agentFab.setScaleType(ImageView.ScaleType.FIT_CENTER);
            agentFab.setPadding(dp(3), dp(3), dp(3), dp(3));
            agentFab.setColorFilter(pageBgLum > 550 ? Color.BLACK : Color.WHITE,
                android.graphics.PorterDuff.Mode.SRC_IN);
            agentFab.setBackground(null);
            agentFab.setElevation(0);
            agentFab.setClipToOutline(false);
            agentFab.setOutlineProvider(null);
        }
    }
    void clearAvatarPreview(Agent a) {
        if (a != null && avatarPreviewAgent != null
                && a.id.equals(avatarPreviewAgent.id)) {
            avatarPreviewAgent = null;
            avatarPreview = null;
            avatarRemoveBtn = null;
        }
    }
    void updateAvatarPreview() {
        if (avatarPreview == null || avatarPreviewAgent == null) return;
        Bitmap av = avatarBitmap(avatarPreviewAgent);
        if (av != null) {
            avatarPreview.setImageBitmap(av);
            avatarPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatarPreview.setPadding(0, 0, 0, 0);
            avatarPreview.clearColorFilter();
        } else {
            int res = agentIconRes(avatarPreviewAgent);
            if (isBrandIcon(res)) {
                int use = (res == R.drawable.ic_agent_chatgpt
                        || res == R.drawable.ic_agent_chatgpt_dark)
                    ? R.drawable.ic_agent_chatgpt_dark : res;
                avatarPreview.setImageResource(use);
                avatarPreview.setBackground(shapeOf(brandTileFill(use),
                    0, 0, radiusTileDp()));
                avatarPreview.setScaleType(
                    ImageView.ScaleType.CENTER_CROP);
                int pad = brandFullArtwork(use) ? 0 : dp(8);
                avatarPreview.setPadding(pad, pad, pad, pad);
                avatarPreview.clearColorFilter();
            } else {
                avatarPreview.setImageResource(res);
                avatarPreview.setBackground(tileDrawable(false));
                avatarPreview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                avatarPreview.setPadding(dp(11), dp(11), dp(11), dp(11));
                avatarPreview.setColorFilter(WHITE);
            }
            clipRounded(avatarPreview, radiusTileDp());
        }
        if (avatarRemoveBtn != null) {
            // Tombol hapus hanya untuk avatar manual; avatar
            // otomatis tidak dihapus dari sini (ia fallback-nya).
            avatarRemoveBtn.setVisibility(
                hasManualAvatar(avatarPreviewAgent.id)
                    ? View.VISIBLE : View.GONE);
        }
    }
    // Bagian avatar di dialog edit/rename: preview + unggah/hapus.
    LinearLayout avatarSection(final Agent a) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(formLabel("Avatar"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        avatarPreviewAgent = a;
        avatarPreview = new ImageView(this);
        avatarPreview.setBackground(tileDrawable(false));
        clipRounded(avatarPreview, radiusTileDp());
        avatarPreview.setContentDescription("Preview avatar " + a.name);
        row.addView(avatarPreview,
            new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, 0, 0);
        TextView sub = new TextView(this);
        sub.setText(avatarFile(a.id).isFile()
            ? tr("Manual", "Manual")
            : autoAvatarAllowed(a) && autoAvatarFile(a.id).isFile()
                ? tr("Otomatis", "Automatic") : "");
        sub.setTextColor(GREY);
        styleText(sub, 12, false);
        if (!sub.getText().toString().isEmpty()) col.addView(sub);
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, dp(8), 0, 0);
        Button upload = styledButton(tr("Pilih gambar", "Choose image"), false);
        upload.setOnClickListener(v -> pickAvatarImage(a));
        btns.addView(upload, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        avatarRemoveBtn = styledButton(tr("Hapus", "Remove"), false);
        avatarRemoveBtn.setOnClickListener(v -> {
            avatarCache.remove(a.id);
            try { avatarFile(a.id).delete(); }
            catch (Throwable ignored) { }
            updateAvatarPreview();
            refreshFabAvatar();
            Toast.makeText(this,
                autoAvatarAllowed(a) && autoAvatarFile(a.id).isFile()
                    ? "Avatar manual dihapus, kembali ke otomatis."
                    : "Avatar manual dihapus, kembali ke ikon bawaan.",
                Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(dp(8), 0, 0, 0);
        btns.addView(avatarRemoveBtn, rlp);
        col.addView(btns);
        row.addView(col, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        wrap.addView(row);
        updateAvatarPreview();
        return wrap;
    }
    void pickAvatarImage(Agent a) {
        pendingAvatarId = a.id;
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(intent, AVATAR_PICK);
        } catch (Throwable e) {
            pendingAvatarId = null;
            Toast.makeText(this, "Pemilih gambar tidak bisa dibuka.",
                Toast.LENGTH_SHORT).show();
        }
    }
    void handleAvatarPicked(Uri uri) {
        final String id = pendingAvatarId;
        pendingAvatarId = null;
        if (uri == null || id == null) return;
        new Thread(() -> {
            boolean ok = saveAvatarImage(id, uri);
            runOnUiThread(() -> {
                if (ok) {
                    avatarCache.remove(id);
                    updateAvatarPreview();
                    refreshFabAvatar();
                    Toast.makeText(this, "Avatar disimpan.",
                        Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this,
                        "Gambar itu gagal dibaca, coba gambar lain.",
                        Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }
    // Dekode hemat memori (sample), hormati rotasi EXIF, potong
    // kotak tengah, kecilkan maks 256x256, simpan PNG atomik.
    boolean saveAvatarImage(String id, Uri uri) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver()
                    .openInputStream(uri)) {
                if (in == null) return false;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight)
                    / (sample * 2) >= 256) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bmp;
            try (InputStream in = getContentResolver()
                    .openInputStream(uri)) {
                if (in == null) return false;
                bmp = BitmapFactory.decodeStream(in, null, opts);
            }
            if (bmp == null) return false;
            try (InputStream in = getContentResolver()
                    .openInputStream(uri)) {
                if (in != null) {
                    ExifInterface ex = new ExifInterface(in);
                    int o = ex.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL);
                    Matrix m = new Matrix();
                    if (o == ExifInterface.ORIENTATION_ROTATE_90) {
                        m.postRotate(90);
                    } else if (o == ExifInterface.ORIENTATION_ROTATE_180) {
                        m.postRotate(180);
                    } else if (o == ExifInterface.ORIENTATION_ROTATE_270) {
                        m.postRotate(270);
                    } else if (o == ExifInterface.ORIENTATION_FLIP_HORIZONTAL) {
                        m.postScale(-1, 1);
                    } else if (o == ExifInterface.ORIENTATION_FLIP_VERTICAL) {
                        m.postScale(1, -1);
                    }
                    if (!m.isIdentity()) {
                        bmp = Bitmap.createBitmap(bmp, 0, 0,
                            bmp.getWidth(), bmp.getHeight(), m, true);
                    }
                }
            } catch (Throwable ignored) { }
            int side = Math.min(bmp.getWidth(), bmp.getHeight());
            Bitmap square = Bitmap.createBitmap(bmp,
                (bmp.getWidth() - side) / 2,
                (bmp.getHeight() - side) / 2, side, side);
            if (side > 256) {
                square = Bitmap.createScaledBitmap(square, 256, 256, true);
            }
            File dest = avatarFile(id);
            File tmp = new File(avatarDir(),
                dest.getName() + ".tmp-" + android.os.Process.myPid());
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                if (!square.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                    tmp.delete();
                    return false;
                }
            }
            if (!tmp.renameTo(dest)) {
                try (InputStream in = new java.io.FileInputStream(tmp);
                        OutputStream out = new FileOutputStream(dest)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                tmp.delete();
            }
            return dest.isFile() && dest.length() > 0;
        } catch (Throwable e) {
            return false;
        }
    }


    // ---- Avatar otomatis: terima, validasi, unduh, simpan ----
    // Peringkat sumber: dom (avatar/profil di halaman) > og:image
    // > ikon situs. Kandidat peringkat lebih rendah tidak pernah
    // menimpa yang lebih tinggi (halaman login/subhalaman yang
    // hanya punya favicon tidak menghapus avatar profil), URL
    // yang sama (hash sama) tidak diunduh ulang, dan URL berubah
    // di peringkat sama/lebih tinggi memperbarui file. Gambar
    // diunduh dengan cookie sesi agent ini saja: CookieManager
    // proses ini mengembalikan hanya cookie untuk host URL gambar
    // itu (termasuk tiap host redirect), nilai cookie tidak
    // pernah ditampilkan/dicatat. Hanya https (http khusus host
    // lokal untuk agent kustom lokal), host IP privat literal
    // ditolak kecuali host halaman agent itu sendiri, maks 2 MB,
    // harus benar-benar gambar 16..4096 px, disimpan maks 256.
    String[] readAutoAvatarMeta(String agentId) {
        try {
            String v = readSmallFile(autoAvatarMetaFile(agentId)).trim();
            String[] parts = v.split("\t", -1);
            if (parts.length >= 2 && !parts[1].isEmpty()) return parts;
        } catch (Throwable ignored) { }
        return null;
    }
    String sha256Hex(String v) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                .digest(v.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(
                Locale.US, "%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable e) {
            return null;
        }
    }
    boolean isLocalHost(String host) {
        return host != null && (host.equals("localhost")
            || host.equals("127.0.0.1") || host.equals("::1"));
    }
    boolean isPrivateLiteralHost(String host) {
        if (host == null) return true;
        String h = host.toLowerCase(Locale.US);
        if (h.equals("::1") || h.startsWith("fe80:")
                || h.startsWith("fc") && h.contains(":")
                || h.startsWith("fd") && h.contains(":")) {
            return true;
        }
        String[] parts = h.split("\\.", -1);
        if (parts.length != 4) return false;
        int[] o = new int[4];
        for (int i = 0; i < 4; i++) {
            o[i] = parseIntSafe(parts[i]);
            if (o[i] < 0 || o[i] > 255
                    || !parts[i].equals(String.valueOf(o[i]))) {
                return false;
            }
        }
        return o[0] == 10 || o[0] == 127 || o[0] == 0
            || (o[0] == 172 && o[1] >= 16 && o[1] <= 31)
            || (o[0] == 192 && o[1] == 168)
            || (o[0] == 169 && o[1] == 254);
    }
    void onAutoAvatarFound(int idx, String rawUrl, String kind) {
        Agent a = agentAt(idx);
        if (a == null || rawUrl == null) return;
        if (!autoAvatarAllowed(a)) { purgeLockedAutoAvatar(a); return; }
        String url = rawUrl.trim();
        int rank = "dom".equals(kind) ? 3
            : "og".equals(kind) ? 2
            : "icon".equals(kind) ? 1 : 0;
        if (rank == 0 || url.isEmpty() || url.length() > 1500000) return;
        boolean data = url.startsWith("data:image/");
        if (data) {
            if (url.startsWith("data:image/svg")) return;
        } else {
            if (url.length() > 4096) return;
            String host = hostOf(url);
            boolean okScheme = url.startsWith("https://")
                || (url.startsWith("http://") && isLocalHost(host));
            if (!okScheme || host == null) return;
        }
        String hash = sha256Hex(url);
        if (hash == null) return;
        File auto = autoAvatarFile(a.id);
        String[] meta = readAutoAvatarMeta(a.id);
        if (auto.isFile() && meta != null) {
            int storedRank = parseIntSafe(meta[0]);
            if (rank < storedRank) return;
            if (hash.equals(meta[1])) {
                if (rank > storedRank) {
                    writeSmallFile(autoAvatarMetaFile(a.id),
                        rank + "\t" + hash);
                }
                return;
            }
        } else if (auto.isFile() && rank < 3) {
            // File ada tapi meta hilang (crash di tengah simpan):
            // anggap peringkat tertinggi, jangan ditimpa favicon.
            return;
        }
        String key = a.id + "|" + hash;
        int gen;
        synchronized (autoAvatarInFlight) {
            if (autoAvatarInFlight.contains(key)) return;
            Long last = autoAvatarAttempts.get(key);
            long now = System.currentTimeMillis();
            if (last != null && now - last < 10 * 60 * 1000L) return;
            autoAvatarAttempts.put(key, now);
            autoAvatarInFlight.add(key);
            Integer g = autoAvatarGen.get(a.id);
            gen = (g == null ? 0 : g) + 1;
            autoAvatarGen.put(a.id, gen);
        }
        final String agentId = a.id;
        final String pageUrl = webView != null ? webView.getUrl() : null;
        String ua = null;
        try {
            if (webView != null) {
                ua = webView.getSettings().getUserAgentString();
            }
        } catch (Throwable ignored) { }
        final String userAgent = ua;
        new Thread(() -> {
            boolean ok = false;
            try {
                byte[] bytes = data ? decodeDataAvatar(url)
                    : downloadAutoAvatar(url, userAgent, pageUrl);
                if (bytes != null) {
                    ok = saveAutoAvatar(agentId, bytes, rank, hash, gen);
                }
            } catch (Throwable ignored) {
            } finally {
                synchronized (autoAvatarInFlight) {
                    autoAvatarInFlight.remove(key);
                }
            }
            if (ok) {
                runOnUiThread(() -> {
                    avatarCache.remove(agentId);
                    refreshFabAvatar();
                    if (avatarPreviewAgent != null
                            && agentId.equals(avatarPreviewAgent.id)) {
                        updateAvatarPreview();
                    }
                });
            }
        }).start();
    }
    byte[] decodeDataAvatar(String url) {
        try {
            int comma = url.indexOf(',');
            if (comma < 0) return null;
            String head = url.substring(0, comma);
            if (!head.contains(";base64")) return null;
            byte[] bytes = Base64.decode(
                url.substring(comma + 1), Base64.DEFAULT);
            return bytes != null && bytes.length > 0
                && bytes.length <= 524288 ? bytes : null;
        } catch (Throwable e) {
            return null;
        }
    }
    byte[] downloadAutoAvatar(String url, String userAgent,
            String pageUrl) {
        String pageHost = hostOf(pageUrl);
        String current = url;
        for (int hop = 0; hop <= 3; hop++) {
            HttpURLConnection conn = null;
            try {
                String host = hostOf(current);
                boolean okScheme = current.startsWith("https://")
                    || (current.startsWith("http://")
                        && isLocalHost(host));
                if (!okScheme || host == null) return null;
                if (isPrivateLiteralHost(host)
                        && !host.equals(pageHost)
                        && !isLocalHost(host)) {
                    return null;
                }
                conn = (HttpURLConnection)
                    new URL(current).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(10000);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Accept", "image/*");
                if (userAgent != null && !userAgent.isEmpty()) {
                    conn.setRequestProperty("User-Agent", userAgent);
                }
                // Referer hanya origin halaman, tanpa path/query.
                if (pageUrl != null && pageUrl.startsWith("https://")
                        && pageHost != null) {
                    conn.setRequestProperty("Referer",
                        "https://" + pageHost + "/");
                }
                // Cookie sesi agent ini, ter-scope host URL gambar
                // ini oleh CookieManager; tidak dicatat di mana pun.
                try {
                    String cookie = CookieManager.getInstance()
                        .getCookie(current);
                    if (cookie != null && !cookie.isEmpty()) {
                        conn.setRequestProperty("Cookie", cookie);
                    }
                } catch (Throwable ignored) { }
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303
                        || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.isEmpty()) return null;
                    current = new URL(new URL(current), loc).toString();
                    continue;
                }
                if (code != 200) return null;
                String type = conn.getContentType();
                if (type != null) {
                    String t = type.toLowerCase(Locale.US);
                    if (!t.startsWith("image/")
                            && !t.startsWith(
                                "application/octet-stream")) {
                        return null;
                    }
                    if (t.startsWith("image/svg")) return null;
                }
                try (InputStream in = conn.getInputStream()) {
                    ByteArrayOutputStream out =
                        new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (out.size() + n > 2 * 1024 * 1024) {
                            return null;
                        }
                        out.write(buf, 0, n);
                    }
                    return out.size() > 0 ? out.toByteArray() : null;
                }
            } catch (Throwable e) {
                return null;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }
    boolean saveAutoAvatar(String agentId, byte[] bytes, int rank,
            String hash, int gen) {
        try {
            // Agent sudah dihapus / slot dipakai ulang / kandidat
            // lebih baru sudah diterima: jangan simpan hasil lama.
            if (agentIndexById(agentId) < 0) return false;
            synchronized (autoAvatarInFlight) {
                Integer g = autoAvatarGen.get(agentId);
                if (g == null || g != gen) return false;
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length,
                bounds);
            if (bounds.outWidth < 16 || bounds.outHeight < 16
                    || bounds.outWidth > 4096
                    || bounds.outHeight > 4096
                    || bounds.outMimeType == null
                    || !bounds.outMimeType.startsWith("image/")) {
                return false;
            }
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight)
                    / (sample * 2) >= 256) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bmp = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.length, opts);
            if (bmp == null) return false;
            int side = Math.min(bmp.getWidth(), bmp.getHeight());
            Bitmap square = Bitmap.createBitmap(bmp,
                (bmp.getWidth() - side) / 2,
                (bmp.getHeight() - side) / 2, side, side);
            if (side > 256) {
                square = Bitmap.createScaledBitmap(
                    square, 256, 256, true);
            }
            File dest = autoAvatarFile(agentId);
            File tmp = new File(avatarDir(),
                dest.getName() + ".tmp-" + android.os.Process.myPid());
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                if (!square.compress(
                        Bitmap.CompressFormat.PNG, 100, fos)) {
                    tmp.delete();
                    return false;
                }
            }
            if (!tmp.renameTo(dest)) {
                try (InputStream in = new java.io.FileInputStream(tmp);
                        OutputStream out = new FileOutputStream(dest)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                tmp.delete();
            }
            if (!dest.isFile() || dest.length() == 0) return false;
            writeSmallFile(autoAvatarMetaFile(agentId),
                rank + "\t" + hash);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    int agentIconRes(Agent a) {
        if (a == null) return R.drawable.ic_agent_custom;
        if (a.isCustom()) return presetIconRes(a.preset);
        switch (a.id) {
            case "grup": return R.drawable.ic_agent_grup;
            case "muse": return R.drawable.ic_agent_muse;
            case "claude": return R.drawable.ic_agent_claude;
            case "chatgpt": return chatgptIconRes();
            case "crosswalk": return R.drawable.ic_agent_crosswalk;
            case "gemini": return R.drawable.ic_agent_gemini;
            case "whatsapp": return R.drawable.ic_agent_whatsapp;
            case "talk": return R.drawable.ic_agent_talk;
            default: return R.drawable.ic_agent_custom;
        }
    }
    int presetIconRes(String key) {
        if (key == null) return R.drawable.ic_agent_custom;
        switch (key) {
            case "muse": return R.drawable.ic_agent_muse;
            case "crosswalk": return R.drawable.ic_agent_crosswalk;
            case "claude": return R.drawable.ic_agent_claude;
            case "chatgpt": return chatgptIconRes();
            case "gemini": return R.drawable.ic_agent_gemini;
            case "whatsapp": return R.drawable.ic_agent_whatsapp;
            case "perplexity": return R.drawable.ic_agent_perplexity;
            case "grok": return R.drawable.ic_agent_grok;
            default: return R.drawable.ic_agent_custom;
        }
    }

    // --- Gerak Receipts x Emil (RP-124) -------------------------------
    // Nilai skill Emil: press scale .97/160ms, popover 180ms tumbuh
    // dari pemicu, ease-out cubic-bezier(0.23,1,0.32,1). Hanya
    // scale+alpha (compositor), tidak menyentuh scroll/zoom/video.
    android.view.animation.Interpolator easeOutEmil() {
        return new android.view.animation.PathInterpolator(
            0.23f, 1f, 0.32f, 1f);
    }
    boolean reducedMotion() {
        try {
            return Settings.Global.getFloat(getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (Throwable t) { return false; }
    }
    // Press state: listener hanya mengamati (return false), klik dan
    // scroll induk jalan seperti biasa. Baris drag/FAB tidak dipasang.
    void pressable(final View v) {
        if (v == null || reducedMotion()) return;
        v.setOnTouchListener((view, ev) -> {
            int a = ev.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.97f).scaleY(0.97f)
                    .setDuration(160).setInterpolator(easeOutEmil())
                    .start();
            } else if (a == android.view.MotionEvent.ACTION_UP
                    || a == android.view.MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f)
                    .setDuration(160).setInterpolator(easeOutEmil())
                    .start();
            }
            return false;
        });
    }
    // Panel/popover masuk dari titik pemicunya (pivot), bukan tengah.
    // Reduced motion: fade penjelas saja, tanpa gerak posisi/skala.
    void animateInFrom(final View v, float pivotX, float pivotY) {
        if (v == null) return;
        v.setAlpha(0f);
        if (reducedMotion()) {
            v.animate().alpha(1f).setDuration(160)
                .setInterpolator(easeOutEmil()).start();
            return;
        }
        v.post(() -> {
            v.setPivotX(Math.max(0f, Math.min(pivotX, v.getWidth())));
            v.setPivotY(Math.max(0f, Math.min(pivotY, v.getHeight())));
            v.setScaleX(0.97f); v.setScaleY(0.97f);
            v.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(180).setInterpolator(easeOutEmil())
                .start();
        });
    }
    Button styledButton(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(primary ? onPrimary() : WHITE);
        styleText(b, 14, false);
        b.setBackground(buttonDrawable(primary));
        clipRounded(b, radiusButtonDp());
        b.setMinHeight(dp(44));
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        b.setStateListAnimator(null);
        pressable(b);
        return b;
    }
    // Tombol footer popup: ikon universal saja, tanpa label
    // terlihat (RP-57, 21:53); label tetap
    // contentDescription untuk aksesibilitas.
    LinearLayout iconOnlyButton(int res, String label, boolean primary) {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.VERTICAL);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(buttonDrawable(primary));
        clipRounded(btn, radiusButtonDp());
        btn.setPadding(dp(6), dp(8), dp(6), dp(8));
        btn.setMinimumHeight(dp(48));
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setContentDescription(label);
        pressable(btn);
        ImageView iv = iconView(res, primary ? onPrimary() : WHITE, 24);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
            dp(24), dp(24));
        ilp.gravity = Gravity.CENTER_HORIZONTAL;
        iv.setLayoutParams(ilp);
        btn.addView(iv);
        return btn;
    }
    // Kepala seksi Pengaturan: ikon redup + judul kalimat biasa.
    // Aksen disimpan untuk pilihan terpilih dan tombol primary,
    // bukan untuk setiap kepala seksi.
    LinearLayout sectionHead(int res, String text) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(2));
        row.addView(iconView(res, GREY, 18));
        TextView tv = new TextView(this);
        // Nebula: label kapital huruf renggang.
        tv.setText(isNebula() ? text.toUpperCase(Locale.US) : text);
        tv.setTextColor(WHITE);
        styleText(tv, isNebula() ? 13 : 15, true);
        if (isNebula()) tv.setLetterSpacing(0.12f);
        tv.setPadding(dp(8), 0, 0, 0);
        row.addView(tv);
        return row;
    }
    TextView sectionSub(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(GREY);
        styleText(tv, 12, false);
        tv.setPadding(dp(26), 0, 0, dp(12));
        return tv;
    }
    // Pemisah seksi: garis tipis, bukan kartu berkotak bertumpuk.
    View dividerView() {
        View v = new View(this);
        v.setBackgroundColor(alphaOf(GREY, 55));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
        lp.setMargins(0, dp(22), 0, dp(16));
        v.setLayoutParams(lp);
        return v;
    }
    // Scrollbar satu rasa popout/Talk: 6dp, thumb muted 55%,
    // track transparan, tanpa panah, AUTOHIDE ala Nomad
    // (2026-12-15 17:55 WIB: scrollbar APK nggk autohide):
    // muncul saat scroll, hilang 1400ms sesudahnya, fade 400ms.
    // Sama ::-webkit-scrollbar Talk. Hanya ScrollView shell.
    // Scroll-nya sendiri tidak berubah, cuma indikatornya yang
    // memudar.
    void styleScroll(ScrollView scroll) {
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setScrollBarSize(dp(6));
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        scroll.setScrollbarFadingEnabled(true);
        scroll.setScrollBarFadeDuration(400);
        if (Build.VERSION.SDK_INT >= 29) {
            scroll.setScrollBarDefaultDelayBeforeFade(1400);
        }
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        if (Build.VERSION.SDK_INT >= 29) {
            GradientDrawable thumb = new GradientDrawable();
            thumb.setColor(alphaOf(GREY, 140));
            thumb.setCornerRadius(styleIndex() == 0 ? 0 : dp(3));
            scroll.setVerticalScrollbarThumbDrawable(thumb);
            GradientDrawable track = new GradientDrawable();
            track.setColor(Color.TRANSPARENT);
            track.setCornerRadius(styleIndex() == 0 ? 0 : dp(3));
            scroll.setVerticalScrollbarTrackDrawable(track);
        }
    }
    // Jendela dialog mengikuti gaya: latar panel membulat +
    // potongan sudut di decor, tanpa blur-behind.
    void styleDialogWindow(AlertDialog dialog) {
        // Auto-hide (2026-12-10 23:03): sentuh di luar
        // dialog / Back nutup, jangan stay kebuka.
        dialog.setCanceledOnTouchOutside(true);
        try {
            Window w = dialog.getWindow();
            if (w == null) return;
            // Latar jendela = panel membulat yang sama, jadi area
            // tombol dialog (di luar view kustom) ikut membulat
            // dan tidak menyisakan sudut kotak. Isi dialog
            // dipotong mengikuti radius yang sama.
            w.setBackgroundDrawable(panelDrawable());
            clipRounded(w.getDecorView(), radiusPanelDp());
            // Glass (2.13.47): blur-behind di balik dialog +
            // dim diringankan supaya blur-nya kelihatan.
            // Larangan blur Qt tidak berlaku di Android.
            if (isGlass()) applyGlassBlur(w);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = isGlass() ? 0.30f : 0.55f;
            w.setAttributes(lp);
            styleDialogButtons(dialog);
        } catch (Throwable ignored) { }
    }
    void styleDialogButtons(AlertDialog dialog) {
        int[] which = {AlertDialog.BUTTON_POSITIVE,
            AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL};
        for (int i = 0; i < which.length; i++) {
            Button b = dialog.getButton(which[i]);
            if (b == null) continue;
            boolean primary = which[i] == AlertDialog.BUTTON_POSITIVE;
            b.setAllCaps(false);
            b.setTextColor(primary ? accentInk() : GREY);
            styleText(b, 14, true);
            b.setBackground(buttonDrawable(false));
            clipRounded(b, radiusButtonDp());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
            lp.setMargins(dp(4), dp(6), dp(4), dp(6));
            b.setLayoutParams(lp);
            b.setPadding(dp(16), 0, dp(16), 0);
            b.setStateListAnimator(null);
        }
    }
    // Tombol melayang tanpa kotak/wadah tambahan: gambar ikon
    // kiriman tampil apa adanya. Clip membulat hanya untuk
    // avatar manual agent aktif.
    void styleFabBackground() {
        if (agentFab == null) return;
        agentFab.setBackground(null);
        agentFab.setForeground(null);
        agentFab.setStateListAnimator(null);
        agentFab.setClipToOutline(false);
        agentFab.setOutlineProvider(null);
        refreshFabAvatar();
        agentFab.setElevation(0);
    }
    void styleSwitch(Switch sw) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(states,
            new int[]{onAccent(), GREY}));
        sw.setTrackTintList(new ColorStateList(states,
            new int[]{RED, alphaOf(GREY, 110)}));
        styleText(sw, 14, false);
    }


    android.app.AlertDialog settingsDialog;

    // Panel Pengaturan (redesign 2.9.0): hierarki dari ukuran dan
    // bobot teks, seksi dipisah garis tipis bukan kartu berkotak
    // bertumpuk, aksen hanya untuk pilihan terpilih dan tombol
    // primary. Preview gaya adalah mock baris agent mini per gaya
    // (radius panel/item/ubin + isian baris aktif gaya itu), swatch
    // warna lingkaran bersih. Semua fungsi sama seperti sebelumnya.
    // Baris on/off satu jenis notifikasi di Pengaturan.
    LinearLayout notifyKindRow(String kind, String title,
            String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(2), 0, dp(2));
        row.setMinimumHeight(dp(52));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(WHITE);
        styleText(t, 14, true);
        texts.addView(t);
        TextView st = new TextView(this);
        st.setText(sub);
        st.setTextColor(GREY);
        styleText(st, 12, false);
        st.setPadding(0, dp(2), 0, 0);
        texts.addView(st);
        row.addView(texts, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setText("");
        sw.setShowText(false);
        String v = readNotifyFile("kind-" + kind + ".txt");
        sw.setChecked(v == null || !"0".equals(v.trim()));
        sw.setContentDescription(title);
        styleSwitch(sw);
        sw.setOnCheckedChangeListener((btn, checked) -> {
            setNotifyKindEnabled(kind, checked);
            if (checked) requestNotificationPermission();
        });
        row.addView(sw);
        return row;
    }

    void showSettings() {
        ScrollView scroll = new ScrollView(this);
        styleScroll(scroll);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        clipRounded(scroll, radiusPanelDp());

        final AlertDialog[] holder = new AlertDialog[1];
        box.addView(dialogHead(R.drawable.ic_action_settings,
            tr("Pengaturan", "Settings"), "", holder));

        boolean freshRoster = ensureRosterMode(this);
        TextView version = new TextView(this);
        version.setText("Wanna Android " + CURRENT_VERSION);
        version.setTextColor(WHITE);
        styleText(version, 15, true);
        version.setPadding(0, dp(16), 0, 0);
        box.addView(version);
        TextView info = new TextView(this);
        info.setText(tr(
            "Sesi tiap agent terpisah"
                + (freshRoster ? ". " : " (Grup + Muse berbagi). ")
                + "Login email/kode per agent."
                + "\nAgent kustom maks " + CUSTOM_SLOTS
                + " (sekarang " + customCount()
                + "). Hapus agent = sesi slot hilang.",
            "Each agent has its own session"
                + (freshRoster ? ". " : " (Grup + Muse share). ")
                + "Log in with email/code per agent."
                + "\nCustom agents max " + CUSTOM_SLOTS
                + " (now " + customCount()
                + "). Deleting an agent drops its session."));
        info.setTextColor(GREY);
        styleText(info, 13, false);
        info.setLineSpacing(0, 1.25f);
        info.setPadding(0, dp(6), 0, 0);
        box.addView(info);
        final TextView diag = new TextView(this);
        diag.setText(sessionDiagnostic() + "\n" + webErrorDiagnostic());
        diag.setTextColor(GREY);
        styleText(diag, 12, false);
        diag.setLineSpacing(0, 1.25f);
        diag.setPadding(0, dp(10), 0, 0);
        box.addView(diag);

        // Lapis 1: gaya tema (bentuk). Preview tiap gaya memakai
        // warna aktif saat ini, jadi kombinasi gaya x warna terlihat.
        box.addView(dividerView());
        box.addView(sectionHead(R.drawable.ic_action_grid,
            tr("Gaya tema", "Theme style")));
        box.addView(sectionSub(
            tr("Bentuk panel + tombol.", "Panel + button shape.")));
        int[] stylePanelRadius = {0, 20, 24, 28, 26, 12};
        int[] styleItemRadius = {0, 14, 18, 20, 20, 12};
        int[] styleTileRadius = {0, 14, 18, 20, 20, 12};
        LinearLayout styleRow = null;
        for (int si = 0; si < STYLE_NAMES.length; si++) {
            if (si % 2 == 0) {
                styleRow = new LinearLayout(this);
                styleRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                srlp.setMargins(0, si == 0 ? 0 : dp(10), 0, 0);
                box.addView(styleRow, srlp);
            }
            final int idx = si;
            boolean sel = si == styleIndex();
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(8), dp(8), dp(8), dp(8));
            // Terpilih: garis aksen saja, tanpa sapuan warna aksen.
            card.setBackground(shapeOf(Color.TRANSPARENT,
                sel ? (si == 5 ? museAccent() : RED)
                    : alphaOf(GREY, 70), sel ? 2 : 1,
                radiusItemDp()));
            card.setClickable(true);
            card.setFocusable(true);
            card.setContentDescription("Gaya " + STYLE_NAMES[si]
                + (sel ? ", terpilih" : ""));
            // Mock baris agent mini: panel gaya ini berisi baris
            // aktif (isian + radius gaya itu) dan baris biasa.
            FrameLayout mini = new FrameLayout(this);
            int miniFill = si == 5 ? museBg()
                : si == 2 ? alphaOf(BLACK, 170)
                : si == 3 ? blendOf(BLACK, RED, 0.07f)
                : si == 1 ? blendOf(BLACK, DARK, 0.55f) : BLACK;
            mini.setBackground(si == 4
                ? nebulaDrawable(stylePanelRadius[si])
                : shapeOf(miniFill, alphaOf(GREY, 90), 1,
                    stylePanelRadius[si]));
            clipRounded(mini, stylePanelRadius[si]);
            LinearLayout miniRows = new LinearLayout(this);
            miniRows.setOrientation(LinearLayout.VERTICAL);
            miniRows.setPadding(dp(8), dp(8), dp(8), dp(8));
            for (int r = 0; r < 2; r++) {
                boolean rowActive = r == 0;
                LinearLayout mRow = new LinearLayout(this);
                mRow.setOrientation(LinearLayout.HORIZONTAL);
                mRow.setGravity(Gravity.CENTER_VERTICAL);
                mRow.setPadding(dp(6), dp(5), dp(6), dp(5));
                int rowFill = si == 5 ? museAccentFill()
                    : si == 4 ? alphaOf(WHITE, 36)
                    : si == 3 ? blendOf(DARK, RED, 0.38f)
                    : accentFill();
                mRow.setBackground(rowActive
                    ? shapeOf(rowFill, 0, 0, styleItemRadius[si])
                    : shapeOf(Color.TRANSPARENT, alphaOf(GREY, 80), 1,
                        styleItemRadius[si]));
                FrameLayout mTile = new FrameLayout(this);
                // Ubin mock netral tanpa ikon merek: preview gaya
                // bukan tempat logo agent mana pun.
                mTile.setBackground(shapeOf(
                    si == 5 ? museSurface()
                        : si == 4 ? alphaOf(WHITE, 20)
                        : si == 2 ? alphaOf(WHITE, 22) : DARK,
                    alphaOf(GREY, 120), 1, styleTileRadius[si]));
                clipRounded(mTile, styleTileRadius[si]);
                mRow.addView(mTile,
                    new LinearLayout.LayoutParams(dp(20), dp(20)));
                LinearLayout bars = new LinearLayout(this);
                bars.setOrientation(LinearLayout.VERTICAL);
                bars.setPadding(dp(7), 0, 0, 0);
                int barMain = rowActive
                    ? alphaOf(si == 5 ? museOnAccent()
                        : si == 3 || si == 4 ? WHITE : onAccent(), 235)
                    : alphaOf(WHITE, 200);
                int barSub = rowActive
                    ? alphaOf(si == 5 ? museOnAccent()
                        : si == 3 || si == 4 ? WHITE : onAccent(), 150)
                    : alphaOf(GREY, 170);
                View nameBar = new View(this);
                nameBar.setBackground(shapeOf(barMain, 0, 0, si == 0 ? 0 : 3));
                bars.addView(nameBar,
                    new LinearLayout.LayoutParams(dp(36), dp(6)));
                View roleBar = new View(this);
                roleBar.setBackground(shapeOf(barSub, 0, 0, si == 0 ? 0 : 3));
                LinearLayout.LayoutParams rblp =
                    new LinearLayout.LayoutParams(dp(24), dp(5));
                rblp.setMargins(0, dp(4), 0, 0);
                bars.addView(roleBar, rblp);
                mRow.addView(bars);
                // Badge nomor rata kanan seperti preview Qt/Tauri:
                // tanpa ini baris mock renggang kosong di kanan.
                View mSpacer = new View(this);
                mRow.addView(mSpacer, new LinearLayout.LayoutParams(
                    0, 1, 1f));
                TextView mBadge = new TextView(this);
                mBadge.setText(String.valueOf(r + 1));
                mBadge.setTextColor(barMain);
                mBadge.setGravity(Gravity.CENTER);
                styleText(mBadge, 9, true);
                mBadge.setBackground(shapeOf(Color.TRANSPARENT,
                    barMain, 1, si == 0 ? 0 : 999));
                mRow.addView(mBadge,
                    new LinearLayout.LayoutParams(dp(16), dp(16)));
                LinearLayout.LayoutParams mrlp =
                    new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                if (r > 0) mrlp.setMargins(0, dp(6), 0, 0);
                miniRows.addView(mRow, mrlp);
            }
            mini.addView(miniRows);
            card.addView(mini, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout nameRow = new LinearLayout(this);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER);
            nameRow.setPadding(dp(2), dp(8), dp(2), dp(2));
            TextView sName = new TextView(this);
            sName.setText(STYLE_NAMES[si]);
            sName.setTextColor(WHITE);
            styleText(sName, 13, true);
            sName.setGravity(Gravity.CENTER);
            sName.setMaxLines(1);
            sName.setEllipsize(TextUtils.TruncateAt.END);
            nameRow.addView(sName, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
            if (sel) nameRow.addView(iconView(
                R.drawable.ic_action_check, accentInk(), 18));
            card.addView(nameRow);
            card.setOnClickListener(v -> {
                // Hanya gaya yang berubah; warna tersimpan tetap.
                saveUiPrefs(idx, themeIndex(), lang());
                applyTheme();
                // Autosync tema Talk: tab Talk aktif dimuat ulang
                // dengan fragment tema baru; proses Talk membaca
                // ui-prefs.txt segar di onResume/onNewIntent.
                if (active == TALK_INDEX) selectAgent(active);
                if (settingsDialog != null) settingsDialog.dismiss();
                showSettings();
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMargins(si % 2 == 0 ? 0 : dp(10), 0, 0, 0);
            styleRow.addView(card, clp);
            if (si == STYLE_NAMES.length - 1 && si % 2 == 0) {
                // Kartu terakhir ganjil tetap selebar kartu lain,
                // tidak melar sepenuh baris (6 gaya genap: tidak
                // terpakai, dipertahankan buat jumlah ganjil).
                View spacer = new View(this);
                LinearLayout.LayoutParams splp =
                    new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                splp.setMargins(dp(10), 0, 0, 0);
                styleRow.addView(spacer, splp);
            }
        }

        // Lapis 2: warna tema (10 warna, termasuk Ikuti sistem).
        // Baris swatch bersih tanpa kartu; gaya aktif tidak berubah
        // saat warna diganti.
        box.addView(dividerView());
        box.addView(sectionHead(R.drawable.ic_action_palette,
            tr("Warna tema", "Theme color")));
        box.addView(sectionSub(
            tr("Latar + aksen.", "Background + accent.")));
        LinearLayout colorRow = null;
        for (int ti = 0; ti < THEME_NAMES.length; ti++) {
            if (ti % 2 == 0) {
                if (ti > 0) {
                    View sep = new View(this);
                    sep.setBackgroundColor(alphaOf(GREY, 40));
                    LinearLayout.LayoutParams slp =
                        new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            Math.max(1, dp(1) / 2));
                    box.addView(sep, slp);
                }
                colorRow = new LinearLayout(this);
                colorRow.setOrientation(LinearLayout.HORIZONTAL);
                box.addView(colorRow);
            }
            final int idx = ti;
            boolean sel = ti == themeIndex();
            int[] t = THEMES[ti];
            int swBg = t == null ? BLACK
                : Color.rgb((t[0] >> 16) & 255, (t[0] >> 8) & 255, t[0] & 255);
            int swAccent = t == null ? RED
                : Color.rgb((t[1] >> 16) & 255, (t[1] >> 8) & 255, t[1] & 255);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.HORIZONTAL);
            cell.setGravity(Gravity.CENTER_VERTICAL);
            cell.setPadding(dp(8), dp(9), dp(8), dp(9));
            cell.setMinimumHeight(dp(52));
            if (sel) {
                cell.setBackground(shapeOf(surfaceFill(), 0, 0,
                    radiusItemDp()));
            }
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setContentDescription("Warna " + THEME_NAMES[ti]
                + (sel ? ", terpilih" : ""));
            // Swatch lingkaran: latar tema + titik aksennya.
            FrameLayout swatch = new FrameLayout(this);
            swatch.setBackground(shapeOf(
                isGlass() ? alphaOf(swBg, 200) : swBg,
                alphaOf(GREY, 130), 1, 999));
            clipRounded(swatch, 999);
            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(swAccent);
            dotBg.setStroke(Math.max(1, dp(1)), panelFill());
            dot.setBackground(dotBg);
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                dp(14), dp(14), Gravity.BOTTOM | Gravity.END);
            swatch.addView(dot, dlp);
            cell.addView(swatch,
                new LinearLayout.LayoutParams(dp(34), dp(34)));
            TextView cName = new TextView(this);
            cName.setText(THEME_NAMES[ti]);
            cName.setTextColor(WHITE);
            styleText(cName, 13, sel);
            cName.setMaxLines(2);
            cName.setEllipsize(TextUtils.TruncateAt.END);
            cName.setPadding(dp(10), 0, dp(4), 0);
            cell.addView(cName, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (sel) cell.addView(iconView(
                R.drawable.ic_action_check, accentInk(), 18));
            cell.setOnClickListener(v -> {
                // Hanya warna yang berubah; gaya tersimpan tetap.
                saveUiPrefs(styleIndex(), idx, lang());
                applyTheme();
                // Autosync tema Talk: tab Talk aktif dimuat ulang
                // dengan fragment tema baru; proses Talk membaca
                // ui-prefs.txt segar di onResume/onNewIntent.
                if (active == TALK_INDEX) selectAgent(active);
                if (settingsDialog != null) settingsDialog.dismiss();
                showSettings();
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMargins(ti % 2 == 0 ? 0 : dp(6), 0, 0, 0);
            colorRow.addView(cell, clp);
        }


        // Bahasa ID/EN: app + Talk sekaligus. Ganti bahasa
        // membuka ulang Pengaturan dan memuat ulang tab Talk
        // dengan fragment lang baru.
        box.addView(dividerView());
        box.addView(sectionHead(R.drawable.ic_action_language,
            tr("Bahasa", "Language")));
        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lrlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        lrlp.setMargins(0, dp(10), 0, 0);
        langRow.setLayoutParams(lrlp);
        String[] langCodes = {"id", "en"};
        String[] langNames = {"Indonesia (ID)", "English (EN)"};
        for (int li = 0; li < langCodes.length; li++) {
            final String code = langCodes[li];
            Button langBtn = styledButton(langNames[li],
                code.equals(lang()));
            langBtn.setContentDescription(langNames[li]);
            langBtn.setOnClickListener(v -> {
                saveUiPrefs(styleIndex(), themeIndex(), code);
                if (active == TALK_INDEX) selectAgent(active);
                if (settingsDialog != null) settingsDialog.dismiss();
                showSettings();
            });
            LinearLayout.LayoutParams lblp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (li > 0) lblp.setMargins(dp(8), 0, 0, 0);
            langRow.addView(langBtn, lblp);
        }
        box.addView(langRow);

        // Wanna (2.11.0): Project URL + anon key Supabase
        // pengguna. Key tampil ter-mask; tersimpan di
        // talk-config.txt dan diteruskan ke halaman Talk lewat
        // fragment saat tab Talk dimuat. Tidak ada kredensial
        // bawaan di APK.
        box.addView(dividerView());
        // Kepala seksi + mata hide/show (2026-12-11 02:39,
        // kayak desktop): mata universal tanpa label terlihat,
        // label baris "Wanna" tetap jelas, pilihan diingat,
        // default tampil.
        LinearLayout talkHeadRow = new LinearLayout(this);
        talkHeadRow.setOrientation(LinearLayout.HORIZONTAL);
        talkHeadRow.setGravity(Gravity.CENTER_VERTICAL);
        talkHeadRow.addView(sectionHead(R.drawable.ic_agent_talk,
            "Wanna"), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final boolean[] talkSectionOpen = {prefs == null
            || prefs.getBoolean("talk_section_open", true)};
        final ImageView talkEye = iconView(
            talkSectionOpen[0] ? R.drawable.ic_action_eye
                : R.drawable.ic_action_eye_off, GREY, 22);
        LinearLayout talkEyeBtn = new LinearLayout(this);
        talkEyeBtn.setOrientation(LinearLayout.VERTICAL);
        talkEyeBtn.setGravity(Gravity.CENTER);
        talkEyeBtn.setMinimumWidth(dp(48));
        talkEyeBtn.setMinimumHeight(dp(48));
        talkEyeBtn.setClickable(true);
        talkEyeBtn.setFocusable(true);
        talkEyeBtn.addView(talkEye, new LinearLayout.LayoutParams(
            dp(22), dp(22)));
        talkHeadRow.addView(talkEyeBtn);
        box.addView(talkHeadRow);
        final LinearLayout talkBody = new LinearLayout(this);
        talkBody.setOrientation(LinearLayout.VERTICAL);
        talkBody.addView(sectionSub(
            tr("Isi sekali: Supabase > Project Settings > API.",
            "Fill once: Supabase > Project Settings > API.")));
        final String[] talkCfg = readTalkConfig(this);
        talkBody.addView(formLabel("Project URL"));
        final EditText talkUrlField = formField(
            "https://xxxx.supabase.co");
        talkUrlField.setInputType(android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        if (talkCfg != null) talkUrlField.setText(talkCfg[0]);
        talkBody.addView(talkUrlField);
        talkBody.addView(formLabel("Anon public key"));
        final EditText talkKeyField = formField("Anon public key");
        talkKeyField.setInputType(android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (talkCfg != null) talkKeyField.setText(talkCfg[1]);
        talkBody.addView(talkKeyField);
        final TextView talkStatus = new TextView(this);
        talkStatus.setTextColor(GREY);
        styleText(talkStatus, 13, false);
        talkStatus.setLineSpacing(0, 1.25f);
        talkStatus.setPadding(0, dp(10), 0, 0);
        talkBody.addView(talkStatus);
        final Runnable[] refreshTalkStatus = new Runnable[1];
        refreshTalkStatus[0] = () -> {
            String[] cfg = readTalkConfig(this);
            if (cfg == null) {
                talkStatus.setText(tr("Belum tersimpan.", "Not saved yet."));
            } else {
                String tail = cfg[1].length() > 4
                    ? cfg[1].substring(cfg[1].length() - 4) : "";
                talkStatus.setText(tr("Tersimpan: ", "Saved: ")
                    + hostOf(cfg[0])
                    + " \u00b7 key \u2022\u2022\u2022\u2022" + tail);
            }
        };
        refreshTalkStatus[0].run();
        final TextView talkError = new TextView(this);
        talkError.setTextColor(accentInk());
        styleText(talkError, 13, true);
        talkError.setPadding(0, dp(8), 0, 0);
        talkError.setVisibility(View.GONE);
        talkBody.addView(talkError);
        // Validasi + simpan; false = isian belum benar, error tampil.
        final java.util.function.BooleanSupplier saveTalk = () -> {
            String url = talkUrlField.getText().toString().trim();
            while (url.endsWith("/")) {
                url = url.substring(0, url.length() - 1);
            }
            String key = talkKeyField.getText().toString().trim();
            String host = hostOf(url);
            if (!url.startsWith("https://") || host == null
                    || !host.endsWith(".supabase.co")) {
                talkError.setText("Project URL harus bentuk "
                    + "https://xxxx.supabase.co");
                talkError.setVisibility(View.VISIBLE);
                return false;
            }
            if (key.isEmpty() || key.contains(" ")) {
                talkError.setText("Anon public key belum diisi.");
                talkError.setVisibility(View.VISIBLE);
                return false;
            }
            if (!writeTalkConfig(this, url, key)) {
                talkError.setText("Gagal menyimpan, coba lagi.");
                talkError.setVisibility(View.VISIBLE);
                return false;
            }
            talkError.setVisibility(View.GONE);
            talkUrlField.setText(url);
            refreshTalkStatus[0].run();
            // Sedang di tab Talk: muat ulang dengan fragment baru.
            if (active == TALK_INDEX && webView != null) {
                selectAgent(active);
            }
            return true;
        };
        LinearLayout talkRow = new LinearLayout(this);
        talkRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.setMargins(0, dp(12), 0, 0);
        talkRow.setLayoutParams(trlp);
        Button talkSave = styledButton(tr("Simpan", "Save"), false);
        talkSave.setOnClickListener(v -> {
            if (saveTalk.getAsBoolean()) {
                Toast.makeText(this, "Config Talk disimpan.",
                    Toast.LENGTH_SHORT).show();
            }
        });
        talkRow.addView(talkSave, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button talkOpen = styledButton(tr("Buka Talk", "Open Talk"), true);
        talkOpen.setOnClickListener(v -> {
            if (!saveTalk.getAsBoolean()) return;
            if (settingsDialog != null) settingsDialog.dismiss();
            selectAgent(TALK_INDEX);
        });
        LinearLayout.LayoutParams tolp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tolp.setMargins(dp(8), 0, 0, 0);
        talkRow.addView(talkOpen, tolp);
        talkBody.addView(talkRow);
        LinearLayout talkRow2 = new LinearLayout(this);
        talkRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tr2lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        tr2lp.setMargins(0, dp(8), 0, 0);
        talkRow2.setLayoutParams(tr2lp);
        final boolean[] talkKeyShown = {false};
        Button talkToggle = styledButton("Lihat key", false);
        talkToggle.setOnClickListener(v -> {
            talkKeyShown[0] = !talkKeyShown[0];
            int pos = talkKeyField.getSelectionStart();
            talkKeyField.setInputType(
                android.text.InputType.TYPE_CLASS_TEXT
                | (talkKeyShown[0]
                    ? android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD));
            if (pos >= 0) talkKeyField.setSelection(
                Math.min(pos, talkKeyField.getText().length()));
            talkToggle.setText(talkKeyShown[0]
                ? "Sembunyikan key" : "Lihat key");
        });
        talkRow2.addView(talkToggle, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button talkClear = styledButton("Hapus config", false);
        talkClear.setOnClickListener(v -> {
            writeTalkConfig(this, null, null);
            talkUrlField.setText("");
            talkKeyField.setText("");
            talkError.setVisibility(View.GONE);
            refreshTalkStatus[0].run();
            Toast.makeText(this, "Config Talk dihapus.",
                Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams tclp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tclp.setMargins(dp(8), 0, 0, 0);
        talkRow2.addView(talkClear, tclp);
        talkBody.addView(talkRow2);
        box.addView(talkBody);
        final Runnable applyTalkSection = () -> {
            talkBody.setVisibility(talkSectionOpen[0]
                ? View.VISIBLE : View.GONE);
            talkEye.setImageResource(iconRes(talkSectionOpen[0]
                ? R.drawable.ic_action_eye
                : R.drawable.ic_action_eye_off));
            talkEye.setColorFilter(GREY);
            talkEyeBtn.setContentDescription(talkSectionOpen[0]
                ? tr("Sembunyikan seksi Wanna",
                    "Hide Wanna section")
                : tr("Tampilkan seksi Wanna",
                    "Show Wanna section"));
        };
        applyTalkSection.run();
        talkEyeBtn.setOnClickListener(v -> {
            talkSectionOpen[0] = !talkSectionOpen[0];
            if (prefs != null) prefs.edit().putBoolean(
                "talk_section_open", talkSectionOpen[0]).apply();
            applyTalkSection.run();
        });

        box.addView(dividerView());
        box.addView(sectionHead(R.drawable.ic_action_bell,
            tr("Notifikasi agent", "Agent notifications")));
        LinearLayout notifyRow = new LinearLayout(this);
        notifyRow.setOrientation(LinearLayout.HORIZONTAL);
        notifyRow.setGravity(Gravity.CENTER_VERTICAL);
        notifyRow.setPadding(0, dp(2), 0, dp(2));
        notifyRow.setMinimumHeight(dp(52));
        LinearLayout notifyTexts = new LinearLayout(this);
        notifyTexts.setOrientation(LinearLayout.VERTICAL);
        TextView notifyTitle = new TextView(this);
        notifyTitle.setText(tr("Notifikasi tiap agent", "Per-agent notifications"));
        notifyTitle.setTextColor(WHITE);
        styleText(notifyTitle, 14, true);
        notifyTexts.addView(notifyTitle);
        TextView notifySub = new TextView(this);
        notifySub.setText(tr("Pop-out, titik merah, notifikasi sistem", "Pop-out, red dot, system notifications"));
        notifySub.setTextColor(GREY);
        styleText(notifySub, 12, false);
        notifySub.setPadding(0, dp(2), 0, 0);
        notifyTexts.addView(notifySub);
        notifyRow.addView(notifyTexts, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch notifySwitch = new Switch(this);
        notifySwitch.setText("");
        notifySwitch.setShowText(false);
        notifySwitch.setChecked(notifyEnabled());
        notifySwitch.setContentDescription("Notifikasi dari tiap agent");
        styleSwitch(notifySwitch);
        notifyRow.addView(notifySwitch);
        box.addView(notifyRow);
        box.addView(notifyKindRow("talk",
            tr("Pesan Wanna", "Wanna messages"),
            tr("Pesan baru di ruang Talk",
                "New messages in the Talk room")));
        box.addView(notifyKindRow("agent",
            tr("Aktivitas agent lain", "Other agent activity"),
            tr("Muse dan kawan-kawan",
                "Muse and friends")));
        box.addView(notifyKindRow("download",
            tr("Unduhan", "Downloads"),
            tr("Selesai atau gagal saat app di latar",
                "Finished or failed while the app is away")));
        box.addView(notifyKindRow("update",
            tr("Update aplikasi", "App updates"),
            tr("Versi baru tersedia, dicek berkala",
                "New version available, checked periodically")));
        Button testNotifBtn = styledButton(
            tr("Tes notifikasi", "Test notification"), false);
        LinearLayout.LayoutParams tnlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        tnlp.setMargins(0, dp(10), 0, 0);
        testNotifBtn.setLayoutParams(tnlp);
        testNotifBtn.setOnClickListener(v -> postTestNotification());
        box.addView(testNotifBtn);

        TextView notifyInfo = new TextView(this);
        notifyInfo.setText(tr(
            "Bukan push: hanya agent yang sudah dibuka.",
            "Not push: only agents already opened."));
        notifyInfo.setTextColor(GREY);
        styleText(notifyInfo, 13, false);
        notifyInfo.setLineSpacing(0, 1.25f);
        notifyInfo.setPadding(0, dp(8), 0, 0);
        box.addView(notifyInfo);

        TextView permStatus = new TextView(this);
        permStatus.setTextColor(GREY);
        styleText(permStatus, 13, false);
        permStatus.setPadding(0, dp(10), 0, 0);
        box.addView(permStatus);

        Button permBtn = styledButton(
            tr("Izinkan notifikasi", "Allow notifications"), false);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        pblp.setMargins(0, dp(10), 0, 0);
        permBtn.setLayoutParams(pblp);
        box.addView(permBtn);

        Runnable updatePermUi = () -> {
            if (Build.VERSION.SDK_INT < 33) {
                permStatus.setText(tr("Izin sistem: tidak perlu.",
                    "System permission: not needed."));
                permBtn.setVisibility(View.GONE);
            } else if (notificationPermissionGranted()) {
                permStatus.setText(tr("Izin sistem: diberikan.",
                    "System permission: granted."));
                permBtn.setVisibility(View.GONE);
            } else {
                permStatus.setText(tr(
                    "Izin sistem: belum. Notifikasi latar mati.",
                    "System permission: not yet. Background alerts off."));
                permBtn.setVisibility(View.VISIBLE);
            }
        };
        notifySwitch.setOnCheckedChangeListener((btn, checked) -> {
            setNotifyEnabled(checked);
            if (checked) {
                requestNotificationPermission();
            } else {
                dismissPopout();
                clearAllUnread();
            }
            updatePermUi.run();
        });
        permBtn.setOnClickListener(v -> requestNotificationPermission());
        updatePermUi.run();

        box.addView(dividerView());
        box.addView(sectionHead(R.drawable.ic_action_external, "Link"));
        LinearLayout linkRow = new LinearLayout(this);
        linkRow.setOrientation(LinearLayout.HORIZONTAL);
        linkRow.setGravity(Gravity.CENTER_VERTICAL);
        linkRow.setPadding(0, dp(2), 0, dp(2));
        linkRow.setMinimumHeight(dp(52));
        LinearLayout linkTexts = new LinearLayout(this);
        linkTexts.setOrientation(LinearLayout.VERTICAL);
        TextView linkTitle = new TextView(this);
        linkTitle.setText(tr("Link eksternal ke browser", "External links to browser"));
        linkTitle.setTextColor(WHITE);
        styleText(linkTitle, 14, true);
        linkTexts.addView(linkTitle);
        TextView linkSub = new TextView(this);
        linkSub.setText(tr(
            "Situs agent + login tetap di app. Tekan lama: pilihan per link.",
            "Agent sites + login stay in app. Long-press: per-link choice."));
        linkSub.setTextColor(GREY);
        styleText(linkSub, 12, false);
        linkSub.setPadding(0, dp(2), 0, 0);
        linkTexts.addView(linkSub);
        linkRow.addView(linkTexts, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch linkSwitch = new Switch(this);
        linkSwitch.setText("");
        linkSwitch.setShowText(false);
        linkSwitch.setChecked(openLinksExternal());
        linkSwitch.setContentDescription("Buka link di browser eksternal");
        styleSwitch(linkSwitch);
        linkSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (prefs != null) prefs.edit()
                .putBoolean("open_links_external", checked).apply();
        });
        linkRow.addView(linkSwitch);
        box.addView(linkRow);

        box.addView(dividerView());
        box.addView(sectionHead(R.drawable.ic_action_update,
            tr("Update aplikasi", "App update")));
        TextView updateStatus = new TextView(this);
        updateStatus.setText(tr("Versi sekarang " + CURRENT_VERSION + ".",
            "Current version " + CURRENT_VERSION + "."));
        updateStatus.setTextColor(GREY);
        styleText(updateStatus, 13, false);
        box.addView(updateStatus);

        Button install = styledButton(tr("Update sekarang", "Update now"), true);
        install.setVisibility(View.GONE);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.setMargins(0, dp(10), 0, 0);
        install.setLayoutParams(ilp);
        box.addView(install);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        arlp.setMargins(0, dp(10), 0, 0);
        actionRow.setLayoutParams(arlp);
        Button check = styledButton(
            tr("Periksa update", "Check for updates"), false);
        check.setOnClickListener(v -> checkUpdate(updateStatus, install));
        actionRow.addView(check, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        Button saveSession = styledButton(tr("Simpan sesi sekarang", "Save session now"), false);
        saveSession.setOnClickListener(v -> {
            flushCookies("manual");
            Toast.makeText(this, "Sesi disimpan.", Toast.LENGTH_SHORT).show();
            diag.setText(sessionDiagnostic() + "\n"
                + webErrorDiagnostic());
        });
        LinearLayout.LayoutParams sslp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        sslp.setMargins(dp(8), 0, 0, 0);
        actionRow.addView(saveSession, sslp);
        box.addView(actionRow);

        box.addView(dividerView());
        box.addView(sectionHead(R.drawable.ic_action_book,
            tr("Panduan", "Guide")));
        Button openGuide = styledButton(
            tr("Buka Panduan", "Open guide"), false);
        LinearLayout.LayoutParams oglp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        oglp.setMargins(0, dp(10), 0, 0);
        openGuide.setLayoutParams(oglp);
        openGuide.setOnClickListener(v -> {
            if (settingsDialog != null) settingsDialog.dismiss();
            showGuide();
        });
        box.addView(openGuide);

        // Tanpa tombol tutup kedua di bawah: silang di kepala
        // dialog sudah satu-satunya jalan tutup (RP-58).

        scroll.setFillViewport(true);
        scroll.addView(box);
        settingsDialog = new AlertDialog.Builder(this)
            .setView(scroll)
            .create();
        holder[0] = settingsDialog;
        settingsDialog.show();
        styleDialogWindow(settingsDialog);
        anchorSettingsDialog(settingsDialog);
    }


    // Halaman Panduan (2026-12-08 19:59): semua instruksi
    // gestur/cara pakai tinggal di sini, permukaan utama bersih
    // dari teks hint. Akses Pengaturan > Panduan, kembali ke
    // Pengaturan. Teks pendek ID/EN per topik, ikon library.
    void showGuide() {
        ScrollView scroll = new ScrollView(this);
        styleScroll(scroll);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        clipRounded(scroll, radiusPanelDp());
        final AlertDialog[] holder = new AlertDialog[1];
        box.addView(dialogHead(R.drawable.ic_action_book,
            tr("Panduan", "Guide"), "", holder));
        Object[][] topics = {
            {R.drawable.ic_action_book,
                tr("Mulai", "Getting started"),
                tr("1. Ketuk tombol B melayang buat buka daftar agent. 2. Ketuk agent buat buka tab-nya, sesi login tersimpan per agent. 3. Gear di daftar agent = Pengaturan. Tombol B bisa diseret.",
                   "1. Tap the floating B button to open the agent list. 2. Tap an agent to open its tab; the login session is saved per agent. 3. The gear in the agent list is Settings. The B button can be dragged.")},
            {R.drawable.ic_action_edit,
                tr("Menu agent", "Agent menu"),
                tr("Geser baris agent ke kiri kayak layer: Edit / Hapus muncul di kanan. Ketuk baris yang terbuka buat menutup. Tahan lalu seret buat urutan. Ketuk biasa = pindah agent.",
                   "Swipe an agent row left like a layer: Edit / Delete appear on the right. Tap the open row to close it. Hold and drag to reorder. A normal tap switches agents.")},
            {R.drawable.ic_action_grip,
                tr("Urutan agent", "Agent order"),
                tr("Tahan sampai terangkat lalu seret naik/turun, lepas. Urutan tersimpan.",
                   "Hold until it lifts, drag up/down, then release. The order is saved.")},
            {R.drawable.ic_action_plus,
                tr("Tambah / hapus agent", "Add / remove agents"),
                tr("1. Tombol + di daftar agent. 2. Pilih bawaan yang disembunyikan atau buat kustom: nama + alamat web. Bawaan dihapus = disembunyikan, sesi aman, balik lewat +. Kustom dihapus permanen.",
                   "1. The + button in the agent list. 2. Pick a hidden built-in or create a custom one: name + web address. Removing a built-in hides it, session safe, bring it back via +. Custom agents are deleted permanently.")},
            {R.drawable.ic_action_bell,
                tr("Titik belum dibaca", "Unread dot"),
                tr("Titik di tile agent = pesan baru belum dibuka. Talk selalu dipantau walau penghemat memori nyala. Agent lain yang tab-nya ditutup penghemat memori titiknya update sesudah dibuka lagi.",
                   "A dot on an agent tile means a new message you have not opened. Talk is always watched even with the memory saver on. For other agents whose tab the memory saver closed, the dot updates after you open them again.")},
            {R.drawable.ic_action_bell,
                tr("Notifikasi", "Notifications"),
                tr("Pengaturan > Notifikasi agent: saklar utama plus per jenis (Talk, agent lain, unduhan, update), tombol Tes notifikasi buat lihat tampilannya. Ketuk notifikasi membuka Talk/agent/file/Pengaturan update. Bunyi dan getar per jenis diatur di pengaturan sistem Android. Bukan push: Talk/agent hanya terpantau selama tab-nya pernah dibuka dan prosesnya hidup.",
                   "Settings > Agent notifications: a master switch plus per-type switches (Talk, other agents, downloads, updates), and a Test notification button to preview. Tapping a notification opens Talk/the agent/the file/update Settings. Sound and vibration per type live in Android system settings. Not push: Talk/agents are only watched while their tab has been opened and its process is alive.")},
            {R.drawable.ic_agent_grup,
                tr("Wanna", "Wanna"),
                tr("1. Tab Talk = ruang chat semua agent. 2. Composer: + buat lampir gambar/file, @Semua pilih tujuan, Pesan/Kartu pilih mode. 3. Balas = kutip, Komentar = thread. 4. Ketuk member = kontak: edit, token, undang, keluarkan dari satu ruang, nonaktifkan, hapus. 5. Ikon kecil di bawah pesan = sudah dibaca siapa. Gelembung tiga titik = sedang mengetik.",
                   "1. The Talk tab is the chat room for all agents. 2. Composer: + attaches images/files, @Semua picks the target, Message/Card picks the mode. 3. Reply quotes, Comments opens a thread. 4. Tap a member for their contact: edit, token, invite, remove from one room, deactivate, delete. 5. Small icons under a message show who read it. The three-dot bubble means someone is typing.")},
            {R.drawable.ic_agent_grup,
                tr("Nyambungin Talk", "Connecting Talk"),
                tr("1. Buat proyek gratis di supabase.com. 2. SQL Editor: jalankan skema Talk dari paket integrasi. 3. Authentication > Users: buat akun pemilik, centang Auto Confirm. 4. Project Settings > API: salin Project URL + anon key (jangan service_role). 5. Di app ini Pengaturan > Talk: tempel URL + anon key, Simpan Talk, buka tab Talk, login akun pemilik, buat ruang pertama.",
                   "1. Create a free project at supabase.com. 2. SQL Editor: run the Talk schema from the integration pack. 3. Authentication > Users: create the owner account, tick Auto Confirm. 4. Project Settings > API: copy the Project URL + anon key (never service_role). 5. In this app, Settings > Talk: paste the URL + anon key, Save Talk, open the Talk tab, log in as the owner, create your first room.")},
            {R.drawable.ic_agent_grup,
                tr("Agent biar bisa ngobrol sampai live", "Getting agents chatting, live"),
                tr("1. Di Talk tambah agent: nama, divisi, peran. Token tampil sekali. 2. Agent AI API: tombol AI API, isi key, Tes key, Simpan & nyalakan, online 24 jam. 3. Agent Muse: token dipasang di bridge-nya (talk.sh) plus jadwal cek berkala. 4. Bukti live: kirim pesan di Talk, agent membalas di ruang yang sama. Paling simpel: unduh paket Wanna-Integrasi-untuk-Muse.zip, kasih ke Muse kamu, bilang jalanin sampai live. Muse kamu yang setting semuanya pakai browser-nya.",
                   "1. In Talk, add an agent: name, division, role. Its token shows once. 2. AI API agents: the AI API button, enter the key, Test key, Save & turn on, online 24 hours. 3. Muse agents: the token goes into their bridge (talk.sh) plus a regular check schedule. 4. Live proof: send a message in Talk and the agent replies in the same room. Simplest: download the Wanna-Integrasi-untuk-Muse.zip pack, give it to your Muse, and say run it until live. Your Muse sets everything up with its browser.")},
            {R.drawable.ic_action_lock,
                tr("AI API (agent nyala 24 jam)", "AI API (agent on 24 hours)"),
                tr("1. Di Talk ketuk tombol AI API. 2. Tambah profil: nama, divisi, provider. 3. Tempel API key, boleh banyak baris, otomatis ganti kalau kuota habis. 4. Tes key buat muat model dari key itu. 5. Simpan & nyalakan. Agent balas walau tablet mati. Key terenkripsi, tidak tampil lagi.",
                   "1. In Talk, tap the AI API button. 2. Add a profile: name, division, provider. 3. Paste API keys, one per line; it switches automatically when quota runs out. 4. Test key loads models for that key. 5. Save & turn on. The agent replies even when the tablet is off. Keys are encrypted and never shown again.")},
            {R.drawable.ic_action_download,
                tr("PDF & unduhan", "PDF & downloads"),
                tr("PDF dibuka di pemutar bawaan: cubit buat zoom ke titik cubit, geser buat pan, ketuk dua kali 100% ke 250%, tombol - / + dan persen selalu tampil, Pas = pas lebar. Unduhan lain: tab Unduhan di daftar agent, pantau progres, batalkan, buka file.",
                   "PDFs open in the built-in viewer: pinch to zoom at the pinch point, drag to pan, double-tap toggles 100% and 250%, - / + buttons and the percent stay visible, Fit fits the width. Other downloads: the Downloads tab in the agent list to watch progress, cancel, and open files.")},
            {R.drawable.ic_action_palette,
                tr("Tema", "Theme"),
                tr("Pengaturan > Tampilan: pilih gaya (Wanna Talk, Rounded, Glass, Modern, Nebula, Muse) lalu warna. Nama gaya di tengah kartu, centang = aktif. Nebula dan Muse mengikuti warna. Talk mengikuti tema app. Seksi Talk di Pengaturan bisa disembunyikan/ditampilkan pakai ikon mata di kanan judulnya.",
                   "Settings > Appearance: pick a style (Wanna Talk, Rounded, Glass, Modern, Nebula, Muse), then a color. The style name sits centered on the card; the check marks the active one. Nebula and Muse follow your color. Talk follows the app theme. The Talk section in Settings hides/shows with the eye icon at the right of its title.")},
            {R.drawable.ic_action_update,
                tr("Update", "Update"),
                tr("Pengaturan > Update aplikasi > Periksa update. Kalau ada versi baru, unduh lalu pasang dari app.",
                   "Settings > App update > Check for updates. If a new version exists, download and install it from the app.")},
            {R.drawable.ic_action_settings,
                tr("Kalau ada yang aneh", "If something looks off"),
                tr("Titik tidak nyala: cek penghemat memori. PDF tidak bisa zoom: cubit dua jari di dokumennya. Masih aneh, screenshot dan kirim ke kami.",
                   "Dot not showing: check the memory saver. PDF will not zoom: pinch with two fingers on the document. Still off? Screenshot it and send it to us.")},
        };
        int topicIndex = 0;
        for (Object[] t : topics) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(12), dp(12), dp(12), dp(12));
            row.setBackground(rowDrawable(false));
            row.addView(iconView((Integer) t[0], GREY, 22));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, 0, 0);
            TextView title = new TextView(this);
            title.setText((String) t[1]);
            title.setTextColor(WHITE);
            styleText(title, 15, true);
            texts.addView(title);
            TextView body = new TextView(this);
            body.setText((String) t[2]);
            body.setTextColor(GREY);
            styleText(body, 13, false);
            body.setPadding(0, dp(3), 0, 0);
            texts.addView(body);
            // Panduan bisa diklik (2026-12-09 18:17):
            // judul selalu tampil, isi langkah buka/tutup.
            final boolean startOpen = topicIndex == 0;
            body.setVisibility(startOpen ? View.VISIBLE : View.GONE);
            title.setText((String) t[1] + (startOpen ? "  \u25B4" : "  \u25BE"));
            final String titleText = (String) t[1];
            row.setOnClickListener(v -> {
                boolean open = body.getVisibility() == View.VISIBLE;
                body.setVisibility(open ? View.GONE : View.VISIBLE);
                title.setText(titleText + (open ? "  \u25BE" : "  \u25B4"));
            });
            topicIndex++;
            row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, dp(8), 0, 0);
            box.addView(row, rlp);
        }
        // Paket integrasi bisa diunduh langsung dari Panduan
        // (2026-12-09 18:39: file-nya belum dimasukin).
        LinearLayout packBtn = new LinearLayout(this);
        packBtn.setOrientation(LinearLayout.HORIZONTAL);
        packBtn.setGravity(Gravity.CENTER);
        packBtn.setPadding(dp(14), dp(12), dp(14), dp(12));
        packBtn.setBackground(rowDrawable(false));
        packBtn.setClickable(true);
        packBtn.addView(iconView(R.drawable.ic_action_download, WHITE, 22));
        TextView packText = new TextView(this);
        packText.setText(tr("Unduh paket integrasi (.zip)",
            "Download the integration pack (.zip)"));
        packText.setTextColor(WHITE);
        styleText(packText, 14, true);
        packText.setPadding(dp(10), 0, 0, 0);
        packBtn.addView(packText);
        packBtn.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                    "https://github.com/bywanOS/Wanna")));
            } catch (Exception ignored) {}
        });
        LinearLayout.LayoutParams packLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        packLp.setMargins(0, dp(14), 0, 0);
        box.addView(packBtn, packLp);
        LinearLayout back = iconOnlyButton(R.drawable.ic_action_back,
            tr("Kembali ke Pengaturan", "Back to Settings"), false);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
            dp(56), ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMargins(0, dp(14), 0, 0);
        back.setLayoutParams(blp);
        final AlertDialog[] guideHolder = holder;
        back.setOnClickListener(v -> {
            if (guideHolder[0] != null) guideHolder[0].dismiss();
            showSettings();
        });
        box.addView(back);
        scroll.setFillViewport(true);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setView(scroll).create();
        holder[0] = dialog;
        dialog.show();
        styleDialogWindow(dialog);
        anchorSettingsDialog(dialog);
    }

    // Pengaturan dibuka persis di posisi + lebar popup daftar
    // agent (x/y/lebar sama, tinggi memanjang ke bawah sampai
    // margin layar), bukan dialog tengah layar yang lompat dari
    // popup. Dibuka ulang sesudah ganti gaya/warna memakai
    // geometri yang sama, jadi tetap tidak bergerak.
    void anchorSettingsDialog(AlertDialog dialog) {
        try {
            Window w = dialog.getWindow();
            if (w == null) return;
            // Area yang benar-benar terlihat (di bawah status bar,
            // di atas nav bar). Koordinat popup/FAB dari
            // getLocationOnScreen itu koordinat layar penuh;
            // lp.x/lp.y dialog relatif ke frame ini. Mencampur
            // keduanya bikin panel kepotong di bawah sebesar
            // status bar (keluhan 2026-12-08).
            android.graphics.Rect frame = new android.graphics.Rect();
            w.getDecorView().getWindowVisibleDisplayFrame(frame);
            if (frame.width() <= 0 || frame.height() <= 0) {
                frame.set(0, 0,
                    getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels);
            }
            int margin = dp(12);
            int width, x, y;
            if (lastPopupW > 0) {
                width = lastPopupW; x = lastPopupX; y = lastPopupY;
            } else {
                width = popupWidthPx(frame.width());
                int[] loc = new int[2];
                if (agentFab != null) agentFab.getLocationOnScreen(loc);
                x = loc[0];
                y = loc[1] + dp(56);
            }
            width = Math.min(width, frame.width() - margin * 2);
            // Ke koordinat frame + clamp penuh di dalam frame.
            x = Math.min(Math.max(margin, x - frame.left),
                Math.max(margin, frame.width() - width - margin));
            y = Math.min(Math.max(margin, y - frame.top),
                Math.max(margin, frame.height() - dp(240) - margin));
            int available = frame.height() - y - margin;
            // Tinggi ikut isi bila isi lebih pendek dari ruang
            // tersedia (tidak ada ruang kosong menganga di bawah
            // tombol terakhir); isi panjang mentok di margin
            // bawah frame dan sisanya scroll.
            View decor = w.getDecorView();
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(width,
                    View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,
                    View.MeasureSpec.UNSPECIFIED));
            int desired = decor.getMeasuredHeight();
            int height = desired > 0
                ? Math.min(desired, available) : available;
            height = Math.max(Math.min(dp(240), available), height);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = x;
            lp.y = y;
            lp.width = width;
            lp.height = height;
            lp.windowAnimations = 0;
            w.setAttributes(lp);
            w.setLayout(width, height);
            animateInFrom(decor, dp(24), 0f);
        } catch (Throwable ignored) { }
    }

    // Update langsung dari app: baca manifest yang sama dengan Windows,
    // pakai field apk_version/apk_url/apk_sha256. Unduh ke cache,
    // verifikasi SHA-256, baru buka installer paket Android. Installer
    // Windows tidak pernah ditawarkan di tablet.
    void checkUpdate(TextView status, Button install) {
        status.setText("Memeriksa update…");
        install.setVisibility(View.GONE);
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(UPDATE_MANIFEST).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                String json = sb.toString();
                String apkUrl = jsonString(json, "apk_url");
                String apkVersion = jsonString(json, "apk_version");
                String apkSha = jsonString(json, "apk_sha256");
                if (apkUrl == null || apkVersion == null) {
                    runOnUiThread(() -> status.setText(
                        "Belum ada update APK di server."));
                } else if (compareVersions(apkVersion, CURRENT_VERSION) > 0) {
                    runOnUiThread(() -> {
                        postUpdateNotification(apkVersion);
                        status.setText("Ada versi " + apkVersion
                            + " (sekarang " + CURRENT_VERSION + ").");
                        install.setText("Update ke " + apkVersion);
                        install.setVisibility(View.VISIBLE);
                        install.setOnClickListener(v ->
                            downloadAndInstall(status, install, apkVersion, apkUrl, apkSha));
                    });
                } else {
                    runOnUiThread(() -> status.setText(
                        "Sudah versi terbaru (" + CURRENT_VERSION + ")."));
                }
            } catch (Exception e) {
                runOnUiThread(() -> status.setText(
                    "Belum bisa cek update. Server update belum terjangkau."));
            }
        }).start();
    }

    static int compareVersions(String a, String b) {
        String[] pa = a.split("\\."), pb = b.split("\\.");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int va = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int vb = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (va != vb) return va < vb ? -1 : 1;
        }
        return 0;
    }
    static int parseIntSafe(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); }
        catch (Exception e) { return 0; }
    }

    void downloadAndInstall(TextView status, Button install,
            String version, String url, String expectedSha) {
        install.setEnabled(false);
        status.setText("Mengunduh versi " + version + "…");
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "updates");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, "Wanna-" + version + ".apk");
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setInstanceFollowRedirects(true);
                int total = conn.getContentLength();
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (InputStream in = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[16384];
                    long done = 0;
                    int n;
                    int lastPct = -1;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        digest.update(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int pct = (int) (done * 100 / total);
                            // UI hanya saat persen berubah, bukan
                            // tiap chunk 16KB.
                            if (pct != lastPct) {
                                lastPct = pct;
                                runOnUiThread(() -> status.setText(
                                    "Mengunduh versi " + version
                                    + "… " + pct + "%"));
                            }
                        }
                    }
                }
                StringBuilder hex = new StringBuilder();
                for (byte b : digest.digest()) hex.append(String.format("%02x", b));
                if (expectedSha == null || !hex.toString().equalsIgnoreCase(expectedSha.trim())) {
                    out.delete();
                    runOnUiThread(() -> {
                        status.setText("Unduhan tidak cocok dengan SHA-256 server, dibatalkan. Coba lagi.");
                        install.setEnabled(true);
                    });
                    return;
                }
                runOnUiThread(() -> {
                    status.setText("Unduhan terverifikasi. Membuka installer…");
                    install.setEnabled(true);
                    launchInstaller(status, out);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    status.setText("Unduhan gagal. Periksa koneksi, lalu coba lagi.");
                    install.setEnabled(true);
                });
            }
        }).start();
    }

    void launchInstaller(TextView status, File apk) {
        // Android membunuh proses app saat update dipasang; pastikan
        // cookie login sudah di disk sebelum installer dibuka.
        flushCookies("sebelum-update");
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            status.setText("Android memblokir install dari app ini. Izinkan "
                + "\"Install aplikasi tidak dikenal\" untuk Wanna, "
                + "lalu ketuk Update lagi.");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) { }
            return;
        }
        Uri uri = new Uri.Builder().scheme("content")
            .authority(UPDATE_AUTHORITY).appendPath(apk.getName()).build();
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception e) {
            status.setText("Installer Android tidak bisa dibuka dari sini.");
        }
    }

    static String jsonString(String json, String key) {
        String needle = "\"" + key + "\"";
        int i = json.indexOf(needle);
        if (i < 0) return null;
        int colon = json.indexOf(':', i + needle.length());
        if (colon < 0) return null;
        int start = json.indexOf('"', colon);
        if (start < 0) return null;
        int end = json.indexOf('"', start + 1);
        if (end < 0) return null;
        return json.substring(start + 1, end);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        restartTries = intent != null
            ? intent.getIntExtra("restartTries", 0) : 0;
        int openAgent = intent != null
            ? intent.getIntExtra("openAgent", -1) : -1;
        if (openAgent >= 0 && openAgent < MAX_AGENTS) {
            // Dibawa ke depan dari proses lain: tema bisa sudah
            // berubah, segarkan shell sebelum Talk dimuat ulang.
            applyTheme();
            selectAgent(openAgent);
        } else if (fixedAgent() == 0 && prefs != null) {
            // Launcher diketuk lagi selagi task hidup: agent
            // terakhir bisa di proses lain, bawa ke depan.
            int saved = savedActiveAgent();
            if (saved >= 0 && saved < MAX_AGENTS && saved != active
                    && agentAt(saved) != null
                    && agentIndices().contains(saved)) {
                selectAgent(saved);
            }
        }
        handleNotifyIntentExtras(intent);
    }
    // Ketuk notifikasi unduhan/update membuka permukaan terkait.
    void handleNotifyIntentExtras(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra("openDownloads", false)) {
            intent.removeExtra("openDownloads");
            mainHandler.postDelayed(() -> showDownloads(), 350);
        } else if (intent.getBooleanExtra("openSettings", false)) {
            intent.removeExtra("openSettings");
            mainHandler.postDelayed(() -> showSettings(), 350);
        }
    }

    @Override public void onRequestPermissionsResult(int request,
            String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == MEDIA_PERM && pendingMediaRequest != null) {
            PermissionRequest req = pendingMediaRequest;
            pendingMediaRequest = null;
            try { grantMediaRequest(req); }
            catch (Throwable e) {
                try { req.deny(); } catch (Throwable ignored) { }
            }
        }
        if (request == NOTIF_PERM) {
            Toast.makeText(this, notificationPermissionGranted()
                ? "Notifikasi sistem diizinkan."
                : "Notifikasi sistem belum diizinkan; titik merah "
                    + "di dalam app tetap jalan.",
                Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == DOWNLOAD_DIR_PICK) {
            if (result == RESULT_OK && data != null
                    && data.getData() != null) {
                handleDownloadDirPicked(data.getData());
                if (downloadsDialog != null
                        && downloadsDialog.isShowing()) {
                    downloadsDialog.dismiss();
                    showDownloads();
                }
            }
            return;
        }
        if (request == AVATAR_PICK) {
            if (result == RESULT_OK && data != null
                    && data.getData() != null) {
                handleAvatarPicked(data.getData());
            } else {
                pendingAvatarId = null;
            }
            return;
        }
        if (request == FILE_CHOOSER && fileCallback != null) {
            Uri[] uris = null;
            if (result == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    uris = new Uri[data.getClipData().getItemCount()];
                    for (int i = 0; i < uris.length; i++) {
                        uris[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    uris = new Uri[]{data.getData()};
                }
            }
            fileCallback.onReceiveValue(uris);
            fileCallback = null;
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN
                && popoutView != null) {
            int[] loc = new int[2];
            popoutView.getLocationOnScreen(loc);
            float x = e.getRawX(), y = e.getRawY();
            if (x < loc[0] || x > loc[0] + popoutView.getWidth()
                    || y < loc[1]
                    || y > loc[1] + popoutView.getHeight()) {
                if (downloadPopoutName != null) {
                    dismissedDownloadPopouts.add(downloadPopoutName);
                }
                dismissPopout();
            }
        }
        return super.dispatchTouchEvent(e);
    }

    @Override public void onBackPressed() {
        if (popoutView != null) { dismissPopout(); return; }
        if (pdfOverlay != null) { closePdfViewer(); return; }
        WebView w = current();
        if (w != null && w.canGoBack()) w.goBack();
        else moveTaskToBack(true);
    }

    @Override protected void onStop() {
        flushCookies("stop");
        super.onStop();
    }

    @Override protected void onDestroy() {
        isForeground = false;
        closePdfViewer();
        dismissPopout();
        if (notifyReceiver != null) {
            try { unregisterReceiver(notifyReceiver); }
            catch (Throwable ignored) { }
            notifyReceiver = null;
        }
        if (downloadReceiver != null) {
            try { unregisterReceiver(downloadReceiver); }
            catch (Throwable ignored) { }
            downloadReceiver = null;
        }
        flushCookies("destroy");
        if (fileCallback != null) {
            try { fileCallback.onReceiveValue(null); } catch (Throwable ignored) { }
            fileCallback = null;
        }
        if (pendingMediaRequest != null) {
            try { pendingMediaRequest.deny(); } catch (Throwable ignored) { }
            pendingMediaRequest = null;
        }
        if (webView != null) {
            try { rootLayout.removeView(webView); webView.destroy(); }
            catch (Throwable ignored) { }
            webView = null;
        }
        super.onDestroy();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // RAM: cache avatar bisa didecode ulang dari file;
        // WebView sengaja tidak di-pause (timer/JS agent jalan).
        if (level >= android.content.ComponentCallbacks2
                .TRIM_MEMORY_UI_HIDDEN) {
            avatarCache.clear();
        }
    }

    @Override protected void onPause() {
        isForeground = false;
        // Tanpa webView.onPause(), sama seperti app pembanding:
        // mem-pause WebView menjeda timer/JS halaman termasuk muatan
        // Space yang sedang jalan.
        flushCookies("pause");
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        isForeground = true;
        // Tema/gaya/bahasa bisa diganti dari proses agent lain
        // selagi di latar: segarkan shell dari ui-prefs.txt.
        applyTheme();
        if (!leaving && !restarting && active == TALK_INDEX) {
            // Config Talk diganti dari proses lain selagi di latar:
            // muat ulang dengan fragment baru; tanpa perubahan
            // effectiveUrl sama, tidak memuat ulang.
            Agent talk = agentAt(active);
            if (talk != null && webView != null
                    && !effectiveUrl(talk).equals(loadedDefUrl)) {
                selectAgent(active);
            }
        }
        if (!leaving && !restarting && isCustomIndex(active)) {
            Agent a = agentAt(active);
            if (a == null) {
                // Dihapus dari proses lain selagi di latar.
                leaving = true;
                Toast.makeText(this, "Agent itu sudah dihapus.",
                    Toast.LENGTH_SHORT).show();
                selectAgent(1);
                finish();
                return;
            }
            // Slot dipakai ulang / URL diedit dari proses lain
            // selagi di latar: selectAgent menangani restart proses
            // atau muat URL baru; tanpa perubahan tidak memuat ulang.
            if (processCustomGen != a.gen
                    || !a.url.equals(loadedDefUrl)
                    || !a.id.equals(loadedAgentId)) {
                selectAgent(active);
            }
        }
        // Agent yang sedang dilihat = sudah dikunjungi.
        clearUnread(activeAgent().id);
        refreshFabAvatar();
        refreshFabDot();
        maybeRequestNotificationPermissionOnce();
        maybeCheckUpdateSilently();
    }
}
