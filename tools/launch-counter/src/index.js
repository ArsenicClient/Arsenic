// Counts how often Arsenic is launched each day.
//
// POST /launch?version=v3.123&edition=main&client=lunar adds 1 to today's total. The request's IP address and headers
// are never read or stored, and nothing in it says who sent it, so two launches cannot be told apart.
// GET / shows the totals, behind the password in the STATS_PASSWORD secret (any user name).

const EDITIONS = new Set(["main", "legit", "visual", "qol", "dev"]);
const CLIENTS = new Set(["lunar", "forge", "vanilla", "other"]);
const DAYS_SHOWN = 90;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/launch")
      return request.method === "POST" ? count(url.searchParams, env) : reply(405, "Use POST");
    if (url.pathname === "/" && request.method === "GET")
      return (await allowed(request, env)) ? stats(env)
        : reply(401, "Password needed", { "WWW-Authenticate": 'Basic realm="Launches", charset="UTF-8"' });
    return reply(404, "Not found");
  },
};

async function count(params, env) {
  const version = params.get("version") ?? "", edition = params.get("edition") ?? "", client = params.get("client") ?? "";
  // only known values, so nothing else can end up in the table
  if (!/^v\d{1,3}\.\d{1,5}$/.test(version) || !EDITIONS.has(edition) || !CLIENTS.has(client))
    return reply(400, "Unknown build");
  await env.DB.prepare(
    "INSERT INTO launches (day, version, edition, client, count) VALUES (date('now'), ?1, ?2, ?3, 1) " +
    "ON CONFLICT DO UPDATE SET count = count + 1").bind(version, edition, client).run();
  return new Response(null, { status: 204 });
}

async function allowed(request, env) {
  const header = request.headers.get("Authorization") ?? "";
  if (!env.STATS_PASSWORD || !header.startsWith("Basic "))
    return false;
  let given;
  try {
    given = new TextDecoder().decode(Uint8Array.from(atob(header.slice(6)), c => c.charCodeAt(0)));
  } catch {
    return false;
  }
  const hash = text => crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  const [a, b] = await Promise.all([hash(given.slice(given.indexOf(":") + 1)), hash(env.STATS_PASSWORD)]);
  return crypto.subtle.timingSafeEqual(a, b);
}

async function stats(env) {
  const since = `date('now', '-${DAYS_SHOWN - 1} days')`;
  const by = column => env.DB.prepare(
    `SELECT ${column} AS name, SUM(count) AS count FROM launches WHERE day >= ${since} GROUP BY 1 ORDER BY 2 DESC LIMIT 20`);
  const [days, versions, editions, clients] = (await env.DB.batch([
    env.DB.prepare(`SELECT day AS name, SUM(count) AS count FROM launches WHERE day >= ${since} GROUP BY 1 ORDER BY 1 DESC`),
    by("version"), by("edition"), by("client"),
  ])).map(result => result.results);
  const sum = rows => rows.reduce((n, row) => n + row.count, 0);
  const today = new Date().toISOString().slice(0, 10);
  // every value is a date, a number or one of the names checked in count(), so none of it needs escaping
  const table = (title, rows) => {
    const most = Math.max(1, ...rows.map(row => row.count));
    return `<section><h2>${title}</h2><table>${rows.map(row => `<tr><th>${row.name}</th><td class="bar"><i style="width:${(row.count / most * 100).toFixed(1)}%"></i></td><td>${row.count.toLocaleString("en")}</td></tr>`).join("") || "<tr><td>Nothing yet</td></tr>"}</table></section>`;
  };
  return new Response(`<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Arsenic launches</title><style>
body{font:15px system-ui;background:#140d0f;color:#efe3e5;max-width:760px;margin:40px auto;padding:0 20px}
h1{font-size:22px}h2{font-size:15px;margin:32px 0 8px}p{color:#b9a5a9}b{font-size:30px;color:#efe3e5;margin-right:6px}
.totals{display:flex;gap:36px;flex-wrap:wrap}table{width:100%;border-collapse:collapse;font-variant-numeric:tabular-nums}
th{font-weight:400;text-align:left;width:110px;padding:4px 0}td{text-align:right;width:70px}td.bar{width:auto}
i{display:block;height:10px;border-radius:5px;background:#dc4360}</style>
<h1>Arsenic launches</h1><div class="totals">
<p><b>${sum(days.filter(d => d.name === today)).toLocaleString("en")}</b>today (UTC)</p>
<p><b>${sum(days.slice(0, 7).filter(d => Date.parse(today) - Date.parse(d.name) < 7 * 864e5)).toLocaleString("en")}</b>last 7 days</p>
<p><b>${sum(days).toLocaleString("en")}</b>last ${DAYS_SHOWN} days</p></div>
${table("Per day", days)}${table("Version", versions)}${table("Edition", editions)}${table("Game", clients)}</html>`,
    { headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store", "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'" } });
}

function reply(status, text, headers = {}) {
  return new Response(text + "\n", { status, headers: { "Cache-Control": "no-store", ...headers } });
}
