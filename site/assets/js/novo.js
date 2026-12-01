// Página inicial nova: botão do aparelho de quem visita, abas TV/celular, versão e tamanho.

const $ = (s, el = document) => el.querySelector(s);
const $$ = (s, el = document) => [...el.querySelectorAll(s)];

const ua = navigator.userAgent;
const isTv = /Android TV|AFT|BRAVIA|GoogleTV|SmartTV|Tizen|Web0S|TV;/i.test(ua);
const isAndroid = /Android/i.test(ua);
// "phone" = celular/tablet Android; "tv" = TV; null = computador ou iPhone (sem app).
const device = isTv ? "tv" : isAndroid ? "phone" : null;

// ------------------------------------------------------------ botão principal
const cta = $("#cta-main");
if (cta && device) {
  const apk = $(`[data-apk="${device}"]`);
  if (apk) {
    cta.href = apk.href;
    cta.setAttribute("download", "");
    cta.querySelector("span:last-child").innerHTML = device === "tv"
      ? "Baixar para esta TV<small>grátis · OnzetecGames.apk</small>"
      : "Baixar para este celular<small>grátis · Android 8 ou mais novo</small>";
  }
}

// ------------------------------------------------------------ cartões de download: o do aparelho primeiro
const dls = $(".n-downloads");
if (dls && device) {
  const mine = $(`[data-dl="${device}"]`, dls);
  mine.classList.add("recommended");
  dls.prepend(mine);
} else if (dls) {
  dls.prepend($('[data-dl="tv"]', dls)); // no computador: a TV primeiro (é para onde vai o arquivo)
}

// ------------------------------------------------------------ como funciona: TV / celular
const como = $("#como");
function setDev(d) {
  como.dataset.devMode = d;
  $$("[data-dev]", como).forEach((b) => b.setAttribute("aria-pressed", String(b.dataset.dev === d)));
}
$$("[data-dev]", como).forEach((b) => b.addEventListener("click", () => setDev(b.dataset.dev)));
setDev(device ?? "tv");

// ------------------------------------------------------------ telas: TV / celular
function setShots(d) {
  $$("[data-shots]").forEach((b) => b.setAttribute("aria-pressed", String(b.dataset.shots === d)));
  $$("[data-shots-of]").forEach((g) => { g.hidden = g.dataset.shotsOf !== d; });
}
$$("[data-shots]").forEach((b) => b.addEventListener("click", () => setShots(b.dataset.shots)));
setShots(device === "phone" ? "phone" : "tv");

// ------------------------------------------------------------ versão e tamanho (quando o site tem os APKs junto)
fetch("version.json", { cache: "no-cache" })
  .then((r) => (r.ok ? r.json() : null))
  .then((v) => { if (v?.versionName) $("#n-version").textContent = `Versão ${v.versionName}.`; })
  .catch(() => {});
const mb = (b) => `${(b / 1048576).toFixed(0)} MB`;
$$("[data-apk]").forEach((a) => {
  if (new URL(a.href, location.href).origin !== location.origin) return; // tamanho só dos arquivos do próprio site
  fetch(a.href, { method: "HEAD" })
    .then((r) => Number(r.headers.get("content-length")))
    .then((n) => { if (n > 0) $(`[data-size="${a.dataset.apk}"]`).textContent = mb(n); })
    .catch(() => {});
});
