'use strict';

// Pop-out notifikasi di dekat tombol melayang. Klik membuka agent-nya;
// kalau didiamkan, proses utama menyembunyikannya lagi (4 detik;
// unduhan selesai/gagal 8 detik, progres maks 20 detik). Tombol
// \u00d7 menutup dan unduhan itu tidak dimunculkan lagi.
// Tile ikon: avatar agent (manual/otomatis) kalau ada; selain itu
// lonceng untuk notifikasi, unduh untuk unduhan + bar progres.

let currentId = null;
let currentDownload = null;

window.wannaTalk.onState((state) => window.applyWannaTheme(state));
window.wannaTalk.getState().then((state) => window.applyWannaTheme(state));

window.wannaTalk.onPopout((raw) => {
  // Normalisasi: Qt kirim {accountId,name,text,download:{...}},
  // Tauri kirim {id,agentName,title,body,downloadId,...}.
  const dl = raw.download || null;
  const payload = {
    id: raw.id || raw.accountId,
    agentName: raw.agentName || raw.name || 'Wanna',
    title: raw.title || raw.text || 'Ada pesan baru',
    body: raw.body || (dl ? dl.filename : ''),
    avatar: raw.avatar,
    downloadId: raw.downloadId || (dl && dl.id),
    downloadState: raw.downloadState || (dl && (dl.state === 'done' ? 'completed' : dl.state)),
    percent: typeof raw.percent === 'number' ? raw.percent
      : (dl && dl.total > 0 ? dl.received / dl.total * 100 : undefined),
  };
  currentId = payload.id;
  currentDownload = payload.downloadId
    ? { id: payload.downloadId, state: payload.downloadState } : null;
  document.getElementById('popout-agent').textContent = payload.agentName;
  document.getElementById('popout-title').textContent = payload.title;
  const body = document.getElementById('popout-body');
  body.textContent = payload.body || '';
  body.hidden = !payload.body;
  const tile = document.getElementById('popout-tile');
  tile.innerHTML = '';
  if (payload.avatar) {
    const img = document.createElement('img');
    img.className = 'avatar-img';
    img.alt = '';
    img.draggable = false;
    img.src = payload.avatar;
    tile.append(img);
  } else {
    tile.innerHTML = window.wannaIcon(currentDownload ? 'download' : 'bell');
  }
  document.getElementById('popout-dot').hidden = !!currentDownload;
  // Payload unduhan tidak membawa persen (total tidak diketahui proses
  // utama), jadi bar berjalan tak tentu saat progres dan penuh saat
  // selesai/gagal. Kalau persen suatu saat ada, bar jadi tentu.
  const progress = document.getElementById('popout-progress');
  const fill = progress.querySelector('.popout-progress-fill');
  progress.hidden = !currentDownload;
  progress.className = 'popout-progress';
  fill.style.width = '';
  if (currentDownload) {
    if (typeof payload.percent === 'number') {
      fill.style.width = Math.max(0, Math.min(100, payload.percent)) + '%';
    } else if (currentDownload.state === 'completed') {
      progress.classList.add('done');
    } else if (currentDownload.state === 'failed') {
      progress.classList.add('failed');
    } else {
      progress.classList.add('indeterminate');
    }
  }
  document.getElementById('popout')
    .setAttribute('aria-label', 'Buka ' + payload.agentName + ': ' + payload.title);
});

// Auto-hide: Esc nutup pop-out (klik di luar + timer di proses utama).
document.addEventListener('keydown', (event) => {
  if (event.key !== 'Escape') return;
  const id = currentDownload ? currentDownload.id : null;
  currentDownload = null;
  currentId = null;
  window.wannaTalk.dismissPopout(id);
});

document.getElementById('popout-close').addEventListener('click', (event) => {
  event.stopPropagation();
  const id = currentDownload ? currentDownload.id : null;
  currentDownload = null;
  currentId = null;
  window.wannaTalk.dismissPopout(id);
});

document.getElementById('popout').addEventListener('click', () => {
  // Pop-out unduhan: selesai membuka file, progres/gagal membuka folder.
  if (currentDownload) {
    window.wannaTalk.openDownload(currentDownload.id,
      currentDownload.state === 'completed' ? 'file' : 'folder');
  } else if (currentId) {
    window.wannaTalk.switchAccount(currentId);
  }
});
