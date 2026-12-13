/* OptiBuy landing — vanilla JS, без зависимостей.
   Всё, что скрыто до JS, включается только классами .js / .js-ready. */
(function () {
  'use strict';

  var root = document.documentElement;
  var hasMM = typeof window.matchMedia === 'function';
  var reduceMQ = hasMM ? window.matchMedia('(prefers-reduced-motion: reduce)') : { matches: false };
  var reduced = !!reduceMQ.matches;
  var lgMQ = hasMM ? window.matchMedia('(min-width: 900px)') : { matches: true };
  var hasIO = 'IntersectionObserver' in window;
  var finePointer = hasMM && window.matchMedia('(hover: hover) and (pointer: fine)').matches;

  var $ = function (s, c) { return (c || document).querySelector(s); };
  var $$ = function (s, c) { return Array.prototype.slice.call((c || document).querySelectorAll(s)); };

  root.classList.add('js-ready');

  /* ---------- 1. Research data -> counters, bars, quotes ---------- */
  var data = null;
  try { data = JSON.parse(document.getElementById('research-data').textContent); } catch (e) { data = null; }
  var get = function (path) {
    return path.split('.').reduce(function (o, k) { return o == null ? o : o[k]; }, data);
  };
  var counters = [];

  if (data) {
    if (data.demo === false) { $$('.pill-demo').forEach(function (el) { el.hidden = true; }); }

    $$('[data-stat]').forEach(function (el) {
      var v = get(el.getAttribute('data-stat'));
      if (v == null) return;
      var vals = Array.isArray(v) ? v : [v];
      el.textContent = vals.join('–');
      counters.push({ el: el, vals: vals });
    });

    $$('[data-bar]').forEach(function (el) {
      var v = get(el.getAttribute('data-bar'));
      var of = el.getAttribute('data-of');
      if (typeof v !== 'number') return;
      if (of) { var d = get(of); if (typeof d === 'number' && d > 0) v = v / d * 100; }
      el.style.setProperty('--v', String(Math.round(v)));
    });

    var qBox = $('#quotes');
    if (qBox && Array.isArray(data.quotes) && data.quotes.length) {
      qBox.textContent = '';
      data.quotes.forEach(function (q, i) {
        var li = document.createElement('li');
        li.className = 'quote reveal';
        li.style.setProperty('--i', String(i));
        var p = document.createElement('p');
        p.textContent = '«' + q.text + '»';
        var f = document.createElement('footer');
        f.textContent = q.who;
        li.appendChild(p); li.appendChild(f);
        qBox.appendChild(li);
      });
    }
  }

  var ease = function (t) { return 1 - Math.pow(1 - t, 3); };
  function runCounter(c) {
    if (c.done) return; c.done = true;
    var start = null, dur = 1500;
    function step(ts) {
      if (start === null) start = ts;
      var t = Math.min(1, (ts - start) / dur), k = ease(t);
      c.el.textContent = c.vals.map(function (n) { return Math.round(n * k); }).join('–');
      if (t < 1) requestAnimationFrame(step);
    }
    requestAnimationFrame(step);
  }
  if (!reduced && hasIO && counters.length) {
    counters.forEach(function (c) { c.el.textContent = c.vals.map(function () { return '0'; }).join('–'); });
    var cio = new IntersectionObserver(function (es) {
      es.forEach(function (e) {
        if (!e.isIntersecting) return;
        cio.unobserve(e.target);
        counters.forEach(function (c) { if (c.el === e.target) runCounter(c); });
      });
    }, { threshold: 0.6 });
    counters.forEach(function (c) { cio.observe(c.el); });
  }

  /* ---------- 2. Reveal on scroll ---------- */
  var reveals = $$('.reveal');
  if (reduced || !hasIO) {
    reveals.forEach(function (el) { el.classList.add('is-visible'); });
  } else {
    var rio = new IntersectionObserver(function (es) {
      es.forEach(function (e) {
        if (e.isIntersecting) { e.target.classList.add('is-visible'); rio.unobserve(e.target); }
      });
    }, { rootMargin: '0px 0px -8% 0px', threshold: 0.08 });
    reveals.forEach(function (el) { rio.observe(el); });
  }

  /* ---------- 3. Header: glass, progress, current section, menu ---------- */
  var header = $('#header');
  var progress = $('.scroll-progress');
  var nativeTimeline = window.CSS && CSS.supports && CSS.supports('animation-timeline: scroll()');
  var parallaxEls = $$('[data-parallax]');
  var ticking = false;

  function onScroll() {
    ticking = false;
    var y = window.pageYOffset || root.scrollTop;
    if (header) header.classList.toggle('is-scrolled', y > 8);
    if (progress && !nativeTimeline) {
      var max = root.scrollHeight - window.innerHeight;
      progress.style.setProperty('--sp', max > 0 ? (y / max).toFixed(4) : '0');
    }
    if (!reduced && lgMQ.matches) {
      var vh = window.innerHeight;
      parallaxEls.forEach(function (el) {
        var r = el.getBoundingClientRect();
        if (r.bottom < -200 || r.top > vh + 200) return;
        var d = (r.top + r.height / 2) - vh / 2;
        var f = parseFloat(el.getAttribute('data-parallax')) || 0;
        var t = Math.max(-46, Math.min(46, d * f));
        el.style.translate = '0 ' + t.toFixed(1) + 'px';
      });
    } else {
      parallaxEls.forEach(function (el) { el.style.translate = ''; });
    }
  }
  window.addEventListener('scroll', function () {
    if (!ticking) { ticking = true; requestAnimationFrame(onScroll); }
  }, { passive: true });
  window.addEventListener('resize', onScroll);
  onScroll();

  var navLinks = $$('.nav a[href^="#"]');
  if (hasIO && navLinks.length) {
    var map = {};
    navLinks.forEach(function (a) { map[a.getAttribute('href')] = a; });
    var nio = new IntersectionObserver(function (es) {
      es.forEach(function (e) {
        var a = map['#' + e.target.id];
        if (!a) return;
        if (e.isIntersecting) { navLinks.forEach(function (l) { l.classList.remove('is-current'); }); a.classList.add('is-current'); }
        else { a.classList.remove('is-current'); }
      });
    }, { rootMargin: '-45% 0px -50% 0px' });
    Object.keys(map).forEach(function (h) { var s = $(h); if (s) nio.observe(s); });
  }

  var menuBtn = $('.menu-btn');
  var nav = $('#site-nav');
  function setMenu(open) {
    if (!menuBtn || !nav) return;
    menuBtn.setAttribute('aria-expanded', open ? 'true' : 'false');
    nav.classList.toggle('is-open', open);
  }
  if (menuBtn && nav) {
    menuBtn.addEventListener('click', function () { setMenu(menuBtn.getAttribute('aria-expanded') !== 'true'); });
    nav.addEventListener('click', function (e) { if (e.target.closest('a')) setMenu(false); });
    document.addEventListener('keydown', function (e) {
      if (e.key === 'Escape' && menuBtn.getAttribute('aria-expanded') === 'true') { setMenu(false); menuBtn.focus(); }
    });
    var onLg = function () { if (lgMQ.matches) setMenu(false); };
    if (lgMQ.addEventListener) lgMQ.addEventListener('change', onLg); else if (lgMQ.addListener) lgMQ.addListener(onLg);
  }

  /* ---------- 4. Device media: images + videos ---------- */
  $$('img.shot').forEach(function (img) {
    img.addEventListener('error', function () {
      img.classList.add('is-missing');
      // no phone still for the suppliers yet: show the laptop instead of an empty phone
      var ph = img.closest('.phone');
      if (ph && /mobile-supplier/.test(img.getAttribute('src') || '')) {
        ph.classList.add('is-gone');
        var lap = ph.parentNode.querySelector('.laptop');
        if (lap) lap.classList.add('force-show', 'is-flat');
      }
    });
  });

  var videos = $$('video[data-variant]');
  function variantOk(v) { var t = v.getAttribute('data-variant'); return t === 'any' || (t === 'desktop') === lgMQ.matches; }

  function prepareVideo(v) {
    if (!variantOk(v) || v.getAttribute('data-ready')) return;
    v.setAttribute('data-ready', '1');
    var poster = v.getAttribute('data-poster');
    if (poster) v.setAttribute('poster', poster);
    if (reduced) { v.removeAttribute('autoplay'); v.pause(); return; }   // only the poster is shown
    var srcs = [['data-webm', 'video/webm'], ['data-mp4', 'video/mp4']];
    var failed = 0;
    srcs.forEach(function (pair) {
      var url = v.getAttribute(pair[0]);
      if (!url) { failed++; return; }
      var s = document.createElement('source');
      s.src = url; s.type = pair[1];
      s.addEventListener('error', function () {
        failed++;
        if (failed >= srcs.length) v.classList.add('is-missing');
      });
      v.appendChild(s);
    });
    v.load();
  }
  function playVideo(v) {
    if (reduced || !variantOk(v)) return;
    prepareVideo(v);
    var p = v.play();
    if (p && p.catch) p.catch(function () {});
  }
  function syncVideos() {
    videos.forEach(function (v) {
      if (!variantOk(v)) { v.pause(); return; }
      prepareVideo(v);
      if (v._inView) playVideo(v);
    });
  }
  // poster for the visible variant right away (hero); sources only when close to the viewport
  videos.forEach(function (v) {
    if (v.hasAttribute('data-eager') && variantOk(v)) {
      var poster = v.getAttribute('data-poster');
      if (poster) v.setAttribute('poster', poster);
    }
  });
  if (hasIO) {
    var vio = new IntersectionObserver(function (es) {
      es.forEach(function (e) {
        var v = e.target;
        v._inView = e.isIntersecting;
        if (e.isIntersecting) playVideo(v); else v.pause();
      });
    }, { rootMargin: '200px 0px', threshold: 0.01 });
    videos.forEach(function (v) { vio.observe(v); });
  }
  var onBp = function () { syncVideos(); onScroll(); };
  if (lgMQ.addEventListener) lgMQ.addEventListener('change', onBp); else if (lgMQ.addListener) lgMQ.addListener(onBp);
  document.addEventListener('visibilitychange', function () {
    videos.forEach(function (v) { if (document.hidden) v.pause(); else if (v._inView) playVideo(v); });
  });

  /* ---------- 5. Laptop tilt flattens when it enters the view ---------- */
  var laptops = $$('.laptop[data-tilt-in]');
  if (reduced || !hasIO) {
    laptops.forEach(function (l) { l.classList.add('is-flat'); });
  } else {
    var lio = new IntersectionObserver(function (es) {
      es.forEach(function (e) {
        if (e.isIntersecting) { e.target.classList.add('is-flat'); lio.unobserve(e.target); }
      });
    }, { threshold: 0.35 });
    laptops.forEach(function (l) { lio.observe(l); });
  }

  /* ---------- 6. "Было -> Стало" board ---------- */
  var board = $('[data-board]');
  if (board) {
    var replay = $('[data-replay]');
    var timer = null;
    var order = function () { board.classList.add('is-ordered'); if (replay && !reduced) replay.hidden = false; };
    if (reduced || !hasIO) {
      order();
    } else {
      var bio = new IntersectionObserver(function (es) {
        es.forEach(function (e) {
          if (e.isIntersecting) { bio.unobserve(board); timer = setTimeout(order, 1100); }
        });
      }, { threshold: 0.55 });
      bio.observe(board);
      if (replay) replay.addEventListener('click', function () {
        replay.hidden = true;
        board.classList.remove('is-ordered');
        clearTimeout(timer);
        timer = setTimeout(order, 1400);
      });
    }
  }

  /* ---------- 7. How it works: active step swaps the device screen ---------- */
  var how = $('[data-how]');
  if (how && hasIO) {
    var steps = $$('.how-step', how);
    var swaps = $$('.swap', how);
    var dots = $$('.dots li', how);
    var setStep = function (n) {
      steps.forEach(function (s) { s.classList.toggle('is-active', s.getAttribute('data-step') === n); });
      swaps.forEach(function (im) { im.classList.toggle('is-on', im.getAttribute('data-for') === n); });
      dots.forEach(function (d, i) { d.classList.toggle('is-on', String(i + 1) === n); });
    };
    var sio = new IntersectionObserver(function (es) {
      es.forEach(function (e) { if (e.isIntersecting) setStep(e.target.getAttribute('data-step')); });
    }, { rootMargin: '-40% 0px -50% 0px' });
    steps.forEach(function (s) { sio.observe(s); });
  }

  /* ---------- 8. Tabs (Кафе / Поставщики / Рынок) ---------- */
  var tabsRoot = $('[data-tabs]');
  if (tabsRoot) {
    var tabs = $$('[role="tab"]', tabsRoot);
    var ink = $('.tab-ink', tabsRoot);
    var panels = tabs.map(function (t) { return document.getElementById(t.getAttribute('aria-controls')); });
    var moveInk = function () {
      var cur = tabs.filter(function (t) { return t.getAttribute('aria-selected') === 'true'; })[0];
      if (!cur || !ink) return;
      ink.style.setProperty('--ink-x', cur.offsetLeft + 'px');
      ink.style.setProperty('--ink-w', cur.offsetWidth + 'px');
    };
    var select = function (idx, focus) {
      tabs.forEach(function (t, i) {
        var on = i === idx;
        t.setAttribute('aria-selected', on ? 'true' : 'false');
        t.tabIndex = on ? 0 : -1;
        if (panels[i]) {
          panels[i].hidden = !on;
          panels[i].classList.toggle('is-shown', on);
        }
      });
      if (focus) tabs[idx].focus();
      moveInk();
      tabs[idx].scrollIntoView({ block: 'nearest', inline: 'nearest' });
    };
    tabs.forEach(function (t, i) {
      t.addEventListener('click', function () { select(i, false); });
      t.addEventListener('keydown', function (e) {
        var n = tabs.length, k = e.key, idx = -1;
        if (k === 'ArrowRight' || k === 'ArrowDown') idx = (i + 1) % n;
        else if (k === 'ArrowLeft' || k === 'ArrowUp') idx = (i - 1 + n) % n;
        else if (k === 'Home') idx = 0;
        else if (k === 'End') idx = n - 1;
        if (idx >= 0) { e.preventDefault(); select(idx, true); }
      });
    });
    panels.forEach(function (p, i) { if (p && i > 0) p.hidden = true; });
    panels[0] && panels[0].classList.remove('is-shown');
    moveInk();
    window.addEventListener('resize', moveInk);
    if (document.fonts && document.fonts.ready) document.fonts.ready.then(moveInk);
  }

  /* ---------- 9. Principles marquee ---------- */
  var mq = $('[data-marquee]');
  if (mq && !reduced) {
    var track = $('.marquee-track', mq);
    if (track) {
      $$('li', track).forEach(function (li) {
        var c = li.cloneNode(true);
        c.setAttribute('aria-hidden', 'true');
        track.appendChild(c);
      });
      mq.classList.add('is-running');
    }
  }

  /* ---------- 10. FAQ filter ---------- */
  var chipsBox = $('.faq-chips');
  if (chipsBox) {
    chipsBox.hidden = false;
    var chips = $$('.fchip', chipsBox);
    var items = $$('.faq details');
    chips.forEach(function (c) {
      c.addEventListener('click', function () {
        var f = c.getAttribute('data-filter');
        chips.forEach(function (x) { x.setAttribute('aria-pressed', x === c ? 'true' : 'false'); });
        items.forEach(function (d) { d.hidden = f !== 'all' && d.getAttribute('data-group') !== f; });
      });
    });
  }

  /* ---------- 11. Pointer tilt on cards ---------- */
  if (finePointer && !reduced) {
    $$('.tilt').forEach(function (el) {
      el.addEventListener('pointermove', function (e) {
        if (e.pointerType !== 'mouse') return;
        var r = el.getBoundingClientRect();
        var x = (e.clientX - r.left) / r.width - 0.5;
        var y = (e.clientY - r.top) / r.height - 0.5;
        el.style.setProperty('--tx', (-y * 5).toFixed(2) + 'deg');
        el.style.setProperty('--ty', (x * 6).toFixed(2) + 'deg');
      });
      el.addEventListener('pointerleave', function () {
        el.style.setProperty('--tx', '0deg');
        el.style.setProperty('--ty', '0deg');
      });
    });
  }

  /* ---------- 12. Contact: one place to set the address ---------- */
  // Set the real href on the first [data-contact] link (inside #contact); the others copy it.
  var primary = $('#contact [data-contact]');
  var href = primary && primary.getAttribute('href');
  if (href && href !== '#') {
    $$('[data-contact]').forEach(function (a) {
      a.setAttribute('href', href);
      a.hidden = false;
      var box = a.closest('.contact');
      if (box) box.hidden = false;
    });
  }

  /* ---------- 13. Hero: flatten the laptop right after load ---------- */
  window.addEventListener('load', function () { onScroll(); });
})();
