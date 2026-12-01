// Manual: busca, seções que abrem e fecham (no celular) e botão de voltar ao topo.

const article = document.querySelector(".manual article");
if (article) {
  // Agrupa cada <h2> com o que vem depois dele numa seção.
  const sections = [];
  let current = null;
  [...article.children].forEach((el) => {
    if (el.matches(".manual-search")) return;
    if (el.tagName === "H2") {
      current = document.createElement("section");
      current.className = "m-sec";
      el.before(current);
      sections.push(current);
    }
    if (current) current.append(el);
  });

  const narrow = matchMedia("(max-width: 760px)");
  const open = (sec, yes = true) => sec.classList.toggle("closed", !yes);
  const sectionOf = (id) => {
    const el = id && document.getElementById(id);
    return el ? el.closest(".m-sec") : null;
  };

  // No celular, tudo fechado menos a primeira seção (ou a do link que trouxe a pessoa).
  function collapseForPhone() {
    if (!narrow.matches) { sections.forEach((s) => open(s)); return; }
    const target = sectionOf(location.hash.slice(1));
    sections.forEach((s, i) => open(s, target ? s === target : i === 0));
  }
  collapseForPhone();
  narrow.addEventListener("change", collapseForPhone);

  sections.forEach((s) => {
    const h = s.querySelector("h2");
    h.setAttribute("role", "button");
    h.tabIndex = 0;
    const toggle = () => { if (narrow.matches) open(s, s.classList.contains("closed")); };
    h.addEventListener("click", toggle);
    h.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); toggle(); } });
  });

  // Links do sumário (e qualquer #âncora): abre a seção antes de rolar até ela.
  function reveal(id) {
    const sec = sectionOf(id);
    if (sec) { sec.hidden = false; open(sec); }
    document.getElementById(id)?.scrollIntoView({ block: "start" });
  }
  document.addEventListener("click", (e) => {
    const a = e.target.closest('a[href^="#"]');
    if (!a || a.getAttribute("href").length < 2) return;
    const id = a.getAttribute("href").slice(1);
    if (!document.getElementById(id)) return;
    e.preventDefault();
    history.replaceState(null, "", "#" + id);
    reveal(id);
  });
  if (location.hash) setTimeout(() => reveal(location.hash.slice(1)), 50);
  addEventListener("hashchange", () => { if (location.hash) reveal(location.hash.slice(1)); });

  // Busca: mostra só as seções com a palavra (sem diferenciar acentos) e marca onde aparece.
  const norm = (t) => t.normalize("NFD").replace(/\p{Mn}+/gu, "").toLowerCase();
  const input = document.getElementById("manual-q");
  const found = document.getElementById("manual-found");
  const original = new Map(sections.map((s) => [s, s.innerHTML]));
  let timer = 0;
  input?.addEventListener("input", () => {
    clearTimeout(timer);
    timer = setTimeout(search, 160);
  });
  function search() {
    const q = norm(input.value.trim());
    let hits = 0;
    sections.forEach((s) => {
      s.innerHTML = original.get(s);
      if (!q) { s.hidden = false; return; }
      const match = norm(s.textContent).includes(q);
      s.hidden = !match;
      if (match) { hits++; open(s); highlight(s, q); }
    });
    if (!q) { collapseForPhone(); found.textContent = ""; return; }
    found.textContent = hits ? `${hits} ${hits === 1 ? "seção encontrada" : "seções encontradas"}` : "Nada encontrado. Tente outra palavra ou veja as Perguntas frequentes.";
  }
  function highlight(root, q) {
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    const nodes = [];
    while (walker.nextNode()) nodes.push(walker.currentNode);
    nodes.forEach((n) => {
      const i = norm(n.data).indexOf(q);
      if (i < 0 || n.parentElement.closest("mark")) return;
      const mid = n.splitText(i);
      mid.splitText(q.length);
      const m = document.createElement("mark");
      m.textContent = mid.data;
      mid.replaceWith(m);
    });
  }

  // Voltar ao topo.
  const top = document.createElement("button");
  top.type = "button";
  top.className = "to-top";
  top.setAttribute("aria-label", "Voltar ao topo");
  top.textContent = "↑";
  top.addEventListener("click", () => scrollTo({ top: 0, behavior: "smooth" }));
  document.body.append(top);
  addEventListener("scroll", () => top.classList.toggle("show", scrollY > 900), { passive: true });
}
