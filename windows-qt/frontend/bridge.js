'use strict';
// Jembatan shell lokal ke proses Qt (C++). API sama persis dengan
// bridge.js versi Tauri supaya overlay/button/popout tidak berubah.
// Transport: perintah lewat console.log berprefix (ditangkap
// javaScriptConsoleMessage di C++), jawaban/event dipanggil balik
// C++ lewat runJavaScript. Hanya shell lokal yang memuat file ini;
// halaman agent remote tidak diberi jembatan.
(function () {
  let seq = 0;
  const pending = new Map();
  const listeners = new Map();
  window.__wannaResolve = (id, ok, payload) => {
    const p = pending.get(id);
    if (!p) return;
    pending.delete(id);
    if (ok) p.resolve(payload); else p.reject(new Error(String(payload)));
  };
  window.__wannaEvent = (event, payload) => {
    (listeners.get(event) || []).forEach((cb) => { try { cb(payload); } catch (e) {} });
  };
  const invoke = (cmd, args) => new Promise((resolve, reject) => {
    const id = ++seq;
    pending.set(id, { resolve, reject });
    console.log('__WANNA_CMD__' + JSON.stringify({ id, cmd, args: args || {} }));
  });
  const listen = (event, callback) => {
    if (!listeners.has(event)) listeners.set(event, []);
    listeners.get(event).push(callback);
  };
  window.wannaTalk = {
    getState: () => invoke('get_state'),
    onState: (callback) => listen('state', callback),
    switchAccount: (id) => invoke('switch_account', { id }),
    addCustomAccount: (input) => invoke('add_custom_account', { input }),
    updateCustomAccount: (id, input) => invoke('update_custom_account', { id, input }),
    renameAccount: (id, name, note, email) => invoke('rename_account', { id, name, note: note || '', email: email || '' }),
    setAccountAvatar: (id, avatar) => invoke('set_account_avatar', { id, avatar: avatar || null }),
    reorderAccounts: (ids) => invoke('reorder_accounts', { ids }),
    hideBuiltinAccount: (id) => invoke('hide_builtin_account', { id }),
    restoreBuiltinAccount: (id) => invoke('restore_builtin_account', { id }),
    deleteCustomAccount: (id, deleteSession) => invoke('delete_custom_account', { id, deleteSession: deleteSession === true }),
    nav: (action) => invoke('nav', { action }),
    openExternal: () => invoke('open_external'),
    toggleOverlay: (kind) => invoke('toggle_overlay', { kind }),
    moveButton: (dx, dy) => invoke('move_button', { dx, dy }),
    closeOverlay: () => invoke('close_overlay'),
    onOverlayKind: (callback) => listen('overlay-kind', callback),
    setNotifications: (enabled) => invoke('set_notifications', { enabled }),
    setMemorySaver: (enabled) => invoke('set_memory_saver', { enabled }),
    setOpenLinksExternal: (enabled) => invoke('set_open_links_external', { enabled }),
    dismissPopout: (downloadId) => invoke('dismiss_popout', { downloadId: downloadId || null }),
    closeAgent: (id) => invoke('close_agent', { id }),
    setTheme: (index) => invoke('set_theme', { index }),
    setThemeStyle: (index) => invoke('set_theme_style', { index }),
    setLanguage: (language) => invoke('set_language', { language }),
    setTalkConfig: (url, anonKey, clearAnonKey) => invoke('set_talk_config',
      { url, anonKey: anonKey || null, clearAnonKey: clearAnonKey === true }),
    onPopout: (callback) => listen('popout', callback),
    openDownload: (id, target) => invoke('open_download', { id, target }),
    chooseDownloadDir: () => invoke('choose_download_dir'),
    copyText: (text) => invoke('copy_text', { text: String(text || '') }),
    checkUpdate: () => invoke('check_update'),
    applyUpdate: () => invoke('apply_update'),
  };
})();
