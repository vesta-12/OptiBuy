(function () {
  'use strict';

  var items = document.querySelectorAll('.reveal');
  var reduce = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  if (reduce || !('IntersectionObserver' in window)) {
    items.forEach(function (el) { el.classList.add('is-visible'); });
  } else {
    var observer = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (entry.isIntersecting) {
          entry.target.classList.add('is-visible');
          observer.unobserve(entry.target);
        }
      });
    }, { rootMargin: '0px 0px -8% 0px', threshold: 0.08 });
    items.forEach(function (el) { observer.observe(el); });
  }

  // Show the contact link only when it has a real address.
  document.querySelectorAll('[data-contact]').forEach(function (a) {
    var href = a.getAttribute('href');
    if (href && href !== '#') { a.hidden = false; var p = a.closest('#contact'); if (p) p.hidden = false; }
  });
})();
