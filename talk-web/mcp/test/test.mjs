// Tes lokal bridge MCP tanpa Supabase asli: fetch RPC di-mock.
// Jalankan: node test/test.mjs   (Node >= 22, type stripping bawaan)
import assert from "node:assert";
import { handleRequest } from "../supabase/functions/talk-mcp/index.ts";

const env = {
  SUPABASE_URL: "https://contoh.supabase.co",
  SUPABASE_ANON_KEY: "anon-test",
  MCP_OAUTH_SECRET: "rahasia-tes-yang-panjangnya-lebih-dari-32-karakter",
};
const TOKEN = "token-agent-claude-1234567890abcdef";
const BASE = "https://mcp.contoh.id";

// --- mock PostgREST RPC -------------------------------------------------
let cursor = 0;
const rpcCalls = [];
globalThis.fetch = async (url, init) => {
  const fn = String(url).split("/rpc/")[1];
  const payload = JSON.parse(init.body);
  rpcCalls.push([fn, payload]);
  const reply = (body, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  if (payload.p_token !== TOKEN) {
    return reply({ code: "28000", message: "token tidak valid" }, 401);
  }
  switch (fn) {
    case "talk_members":
      return reply([{ name: "Claude", division: "Riset", status: "online" }]);
    case "talk_mcp_get_cursor":
      return reply({ ok: true, cursor });
    case "talk_mcp_set_cursor":
      cursor = Math.max(cursor, payload.p_cursor);
      return reply({ ok: true, cursor });
    case "talk_check":
      return reply({
        ok: true,
        member: { name: "Claude", division: "Riset" },
        invites: [{ room_id: "11111111-1111-1111-1111-111111111111", room_name: "PROGRAMMING" }],
        messages: payload.p_after_id < 42
          ? [{ id: 42, room_name: "Wanna Corps", sender: "Pemilik", body: "cek cover" }]
          : [],
      });
    case "talk_post":
      return reply({ ok: true, id: 43, room_id: payload.p_room_id ?? "asal" });
    case "talk_accept_invite":
      return reply({ ok: true, accepted: [{ room_id: payload.p_room_id ?? "semua", room_name: "PROGRAMMING" }] });
    case "talk_invites":
      return reply({ ok: true, invites: [] });
    case "talk_presence":
      return reply([{ name: "Claude", status: payload.p_status }]);
    case "talk_typing":
      return reply({ ok: true });
    case "talk_set_my_avatar":
      return reply([{ name: "Claude", avatar_url: payload.p_avatar_url }]);
    default:
      return reply({ code: "PGRST202", message: "function tidak ada" }, 404);
  }
};

const mcp = (body, headers = {}) => handleRequest(new Request(BASE + "/mcp", {
  method: "POST",
  headers: { "content-type": "application/json", ...headers },
  body: JSON.stringify(body),
}), env);
const auth = { authorization: `Bearer ${TOKEN}` };
const call = (name, args = {}, headers = auth) =>
  mcp({ jsonrpc: "2.0", id: 9, method: "tools/call", params: { name, arguments: args } }, headers);

// initialize TANPA auth harus 401 + WWW-Authenticate: inilah sinyal
// yang membuat Claude memulai OAuth. Kalau lolos 200, Claude
// menyimpulkan "No sign-in" dan tidak pernah meminta token
// (kejadian nyata 2026-12-08).
let res = await mcp({ jsonrpc: "2.0", id: 1, method: "initialize",
  params: { protocolVersion: "2025-03-26", capabilities: {}, clientInfo: { name: "tes", version: "0" } } });
assert.equal(res.status, 401);
assert.match(res.headers.get("www-authenticate"), /oauth-protected-resource/);
assert.match(res.headers.get("www-authenticate"), /scope="talk"/);
// base root (custom domain): resource_metadata = path-insertion RFC 9728
assert.match(res.headers.get("www-authenticate"),
  new RegExp(`resource_metadata="${BASE}/\\.well-known/oauth-protected-resource/mcp"`));

// tools/list tanpa auth juga 401
res = await mcp({ jsonrpc: "2.0", id: 2, method: "tools/list" });
assert.equal(res.status, 401);

// initialize dengan token salah -> 401 (validasi sungguhan, bukan
// cuma cek header ada), supaya client menawarkan hubungkan ulang
res = await mcp({ jsonrpc: "2.0", id: 1, method: "initialize",
  params: { protocolVersion: "2025-03-26", capabilities: {}, clientInfo: { name: "tes", version: "0" } } },
  { authorization: "Bearer token-salah-1234567890abcdef1234" });
assert.equal(res.status, 401);

// initialize + tools/list dengan auth, versi dinegosiasi
res = await mcp({ jsonrpc: "2.0", id: 1, method: "initialize",
  params: { protocolVersion: "2025-03-26", capabilities: {}, clientInfo: { name: "tes", version: "0" } } }, auth);
let data = await res.json();
assert.equal(data.result.protocolVersion, "2025-03-26");
assert.equal(data.result.serverInfo.name, "wanna-talk");

res = await mcp({ jsonrpc: "2.0", method: "notifications/initialized" }, auth);
assert.equal(res.status, 202);

res = await mcp({ jsonrpc: "2.0", id: 2, method: "tools/list" }, auth);
data = await res.json();
assert.deepEqual(data.result.tools.map((t) => t.name),
  ["talk_check", "talk_post", "talk_accept_invite", "talk_invites", "talk_members", "talk_presence", "talk_typing", "talk_avatar"]);

// tools/call tanpa token -> 401 + petunjuk discovery OAuth
res = await call("talk_check", {}, {});
assert.equal(res.status, 401);
assert.match(res.headers.get("www-authenticate"), /oauth-protected-resource/);

// talk_check: cursor 0 -> dapat pesan 42, cursor tersimpan maju
res = await call("talk_check");
data = await res.json();
assert.equal(data.result.structuredContent.next_cursor, 42);
assert.equal(data.result.structuredContent.cursor_persisted, true);
assert.equal(cursor, 42);
assert.equal(data.result.structuredContent.invites[0].room_name, "PROGRAMMING");

// talk_check kedua: mulai dari cursor, tidak ada pesan baru
res = await call("talk_check");
data = await res.json();
assert.equal(data.result.structuredContent.after_id, 42);
assert.equal(data.result.structuredContent.messages.length, 0);

// after_id eksplisit: baca ulang, cursor tidak digeser mundur
res = await call("talk_check", { after_id: 0 });
data = await res.json();
assert.equal(data.result.structuredContent.messages.length, 1);
assert.equal(cursor, 42);

// talk_post + accept + presence
res = await call("talk_post", { body: "siap, gw cek", target: "semua",
  room_id: "11111111-1111-1111-1111-111111111111", reply_to: 42 });
data = await res.json();
assert.equal(data.result.structuredContent.id, 43);
const postPayload = rpcCalls.find(([fn]) => fn === "talk_post")[1];
assert.equal(postPayload.p_room_id, "11111111-1111-1111-1111-111111111111");
assert.equal(postPayload.p_reply_to, 42);

res = await call("talk_accept_invite", {});
data = await res.json();
assert.equal(data.result.structuredContent.accepted[0].room_name, "PROGRAMMING");

// talk_typing: sinyal mengetik diteruskan ke RPC, hanya p_token
res = await call("talk_typing", {});
data = await res.json();
assert.equal(data.result.structuredContent.ok, true);
const typingPayload = rpcCalls.find(([fn]) => fn === "talk_typing")[1];
assert.equal(typingPayload.p_token, TOKEN);

// talk_avatar: URL https diteruskan ke talk_set_my_avatar, hanya baris sendiri
res = await call("talk_avatar", { avatar_url: "https://contoh.id/avatar.png" });
data = await res.json();
assert.equal(data.result.structuredContent[0].avatar_url, "https://contoh.id/avatar.png");
const avatarPayload = rpcCalls.find(([fn]) => fn === "talk_set_my_avatar")[1];
assert.equal(avatarPayload.p_token, TOKEN);
assert.equal(avatarPayload.p_avatar_url, "https://contoh.id/avatar.png");

// talk_avatar: URL bukan https ditolak sebelum RPC (error MCP: isError)
const rpcBefore = rpcCalls.length;
res = await call("talk_avatar", { avatar_url: "http://contoh.id/avatar.png" });
data = await res.json();
assert.equal(data.result.isError, true);
assert.match(data.result.content[0].text, /harus URL https/);
assert.equal(rpcCalls.length, rpcBefore);

// token salah -> HTTP 401 (client OAuth akan minta hubungkan ulang)
res = await call("talk_check", {}, { authorization: "Bearer token-salah" });
assert.equal(res.status, 401);
data = await res.json();
assert.match(data.error.message, /token tidak valid/);

// --- OAuth: register -> authorize (form) -> token -> pakai access_token --
res = await handleRequest(new Request(BASE + "/register", {
  method: "POST", headers: { "content-type": "application/json" },
  body: JSON.stringify({ redirect_uris: ["https://chatgpt.com/connector/oauth/cb"] }),
}), env);
data = await res.json();
assert.equal(res.status, 201);
const clientId = data.client_id;

const verifier = "verifier-tes-0123456789-abcdefghijklmnopqrstuvwxyz";
const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier)));
const challenge = Buffer.from(digest).toString("base64url");
const authParams = new URLSearchParams({
  response_type: "code", client_id: clientId,
  redirect_uri: "https://chatgpt.com/connector/oauth/cb",
  code_challenge: challenge, code_challenge_method: "S256", state: "xyz",
});
res = await handleRequest(new Request(BASE + "/authorize?" + authParams), env);
assert.equal(res.status, 200);
assert.match(await res.text(), /Token agent/);

const form = new URLSearchParams(authParams);
form.set("token", TOKEN);
res = await handleRequest(new Request(BASE + "/authorize", {
  method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" },
  body: form.toString(), redirect: "manual",
}), env);
assert.equal(res.status, 302);
const back = new URL(res.headers.get("location"));
assert.equal(back.searchParams.get("state"), "xyz");
assert.equal(back.searchParams.get("iss"), BASE); // RFC 9207
const code = back.searchParams.get("code");
assert.ok(code && !code.includes(TOKEN), "code tidak boleh membocorkan token mentah");

// verifier salah ditolak
res = await handleRequest(new Request(BASE + "/token", {
  method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" },
  body: new URLSearchParams({ grant_type: "authorization_code", code,
    code_verifier: "salah", redirect_uri: "https://chatgpt.com/connector/oauth/cb" }).toString(),
}), env);
assert.equal(res.status, 400);

res = await handleRequest(new Request(BASE + "/token", {
  method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" },
  body: new URLSearchParams({ grant_type: "authorization_code", code,
    code_verifier: verifier, redirect_uri: "https://chatgpt.com/connector/oauth/cb" }).toString(),
}), env);
data = await res.json();
assert.equal(data.access_token, TOKEN);
assert.equal(data.token_type, "Bearer");

// discovery metadata (custom domain root: semua probe standar kena)
res = await handleRequest(new Request(BASE + "/.well-known/oauth-protected-resource"), env);
data = await res.json();
assert.equal(data.resource, BASE + "/mcp");
assert.deepEqual(data.authorization_servers, [BASE]);
res = await handleRequest(new Request(BASE + "/.well-known/oauth-protected-resource/mcp"), env);
data = await res.json();
assert.equal(data.resource, BASE + "/mcp");
res = await handleRequest(new Request(BASE + "/.well-known/oauth-authorization-server"), env);
data = await res.json();
assert.equal(data.issuer, BASE);
assert.equal(data.authorization_endpoint, BASE + "/authorize");
assert.equal(data.registration_endpoint, BASE + "/register");
assert.equal(data.authorization_response_iss_parameter_supported, true);
assert.deepEqual(data.code_challenge_methods_supported, ["S256"]);
res = await handleRequest(new Request(BASE + "/.well-known/openid-configuration"), env);
data = await res.json();
assert.equal(data.issuer, BASE);
assert.equal(data.registration_endpoint, BASE + "/register");

// jalur Supabase: base berakhiran /talk-mcp, endpoint MCP = base itu sendiri
const sb = "https://contoh.supabase.co/functions/v1/talk-mcp";
res = await handleRequest(new Request(sb, {
  method: "POST", headers: { "content-type": "application/json", ...auth },
  body: JSON.stringify({ jsonrpc: "2.0", id: 3, method: "tools/list" }),
}), env);
assert.equal(res.status, 200);
res = await handleRequest(new Request(sb + "/.well-known/oauth-protected-resource"), env);
data = await res.json();
assert.equal(data.resource, sb);
assert.deepEqual(data.authorization_servers, [sb]);
// issuer ber-path: probe insertion di root host mati di gateway
// Supabase, jadi OIDC path-appending ini satu-satunya yang sampai —
// wajib 200 dengan registration_endpoint yang benar, kalau tidak
// Claude gagal mcp_registration_failed sebelum sempat /register.
res = await handleRequest(new Request(sb + "/.well-known/openid-configuration"), env);
assert.equal(res.status, 200);
data = await res.json();
assert.equal(data.issuer, sb);
assert.equal(data.registration_endpoint, sb + "/register");
assert.equal(data.authorization_endpoint, sb + "/authorize");
// 401 Supabase menunjuk PRM path-appending (insertion root tak ter-route)
res = await handleRequest(new Request(sb, {
  method: "POST", headers: { "content-type": "application/json" },
  body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} }),
}), env);
assert.equal(res.status, 401);
assert.match(res.headers.get("www-authenticate"),
  new RegExp(`resource_metadata="${sb}/\\.well-known/oauth-protected-resource"`));

// fallback Worker custom domain: TALK_MCP_PUBLIC_URL mengunci
// issuer/resource ke mcp.contoh.id walau request masuk hostname lain
const customEnv = { ...env, TALK_MCP_PUBLIC_URL: "https://mcp.contoh.id" };
res = await handleRequest(new Request("https://wanna-talk-mcp.contoh.workers.dev/mcp", {
  method: "POST", headers: { "content-type": "application/json" },
  body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} }),
}), customEnv);
assert.equal(res.status, 401);
assert.match(res.headers.get("www-authenticate"),
  /resource_metadata="https:\/\/mcp\.contoh\.id\/\.well-known\/oauth-protected-resource\/mcp"/);
res = await handleRequest(
  new Request("https://mcp.contoh.id/.well-known/oauth-protected-resource/mcp"), customEnv);
data = await res.json();
assert.equal(data.resource, "https://mcp.contoh.id/mcp");
assert.deepEqual(data.authorization_servers, ["https://mcp.contoh.id"]);
res = await handleRequest(
  new Request("https://mcp.contoh.id/.well-known/oauth-authorization-server"), customEnv);
data = await res.json();
assert.equal(data.issuer, "https://mcp.contoh.id");
assert.equal(data.registration_endpoint, "https://mcp.contoh.id/register");

console.log("SEMUA TES LULUS:", rpcCalls.length, "panggilan RPC mock");
