/* D-42: «Оставить заявку» — popup with the application form. Vanilla JS, no dependencies. */
(function () {
  'use strict';

  var WAIT_LIMIT_MS = 90000;
  var RETRY_PAUSE_MS = 3000;
  var TEXT = {
    title: 'Оставить заявку',
    lead: 'Мы рассмотрим заявку вручную, свяжемся с вами и откроем доступ к пилоту.',
    phone: 'Телефон', email: 'E-mail', org: 'Название организации', type: 'Кто вы',
    cafe: 'Заведение', supplier: 'Поставщик',
    consent: 'Нажимая «Отправить», вы соглашаетесь на обработку контактных данных, чтобы мы ответили на заявку.',
    send: 'Отправить', sending: 'Отправляем…', close: 'Закрыть',
    waking: 'Сервер просыпается, отправляем заявку…',
    phoneBad: 'Введите казахстанский номер: +7 700 000 00 00',
    emailBad: 'Введите e-mail, например name@example.com',
    orgBad: 'Укажите название организации (до 200 символов)',
    typeBad: 'Выберите, кто вы',
    rate: 'Слишком много заявок. Попробуйте позже.',
    invalid: 'Проверьте поля формы: сервер не принял часть данных.',
    failed: 'Не удалось отправить заявку. Попробуйте ещё раз чуть позже.',
    timeout: 'Сервер не ответил за полторы минуты. Данные сохранены в форме, повторите отправку.',
    doneTitle: 'Заявка отправлена', doneText: 'Мы свяжемся с вами.'
  };

  var dialog = null, form = null, status = null, submit = null, opener = null, sending = false;

  function el(tag, attrs, children) {
    var node = document.createElement(tag);
    Object.keys(attrs || {}).forEach(function (key) {
      if (key === 'text') node.textContent = attrs[key];
      else node.setAttribute(key, attrs[key]);
    });
    (children || []).forEach(function (child) { node.appendChild(child); });
    return node;
  }

  function field(id, label, input) {
    return el('div', { 'class': 'apply-field' }, [
      el('label', { 'for': id, text: label }), input, el('p', { 'class': 'apply-error', id: id + '-err', 'data-err': input.name })
    ]);
  }

  function textInput(id, type, extra) {
    var attrs = { id: id, name: id, type: type, 'aria-describedby': id + '-err' };
    Object.keys(extra || {}).forEach(function (k) { attrs[k] = extra[k]; });
    return el('input', attrs);
  }

  /* +7 700 000 00 00 from anything: 8…, +7…, 7…, 701… (no code), pasted with spaces or dashes. */
  function formatPhone(raw) {
    var text = String(raw);
    var digits = text.replace(/\D/g, '');
    if (!digits) return '';
    if (text.indexOf('+') === -1 && digits.length === 10) digits = '7' + digits;
    else if (digits.charAt(0) === '8') digits = '7' + digits.slice(1);
    else if (digits.charAt(0) !== '7') digits = '7' + digits;
    /* the field already shows +7, and the person types 8 701… or 7 701… after it */
    if (digits.charAt(1) === '8') digits = '7' + digits.slice(2);
    else if (digits.length === 12 && digits.slice(0, 3) === '777') digits = digits.slice(1);
    digits = digits.slice(0, 11);
    var d = digits.slice(1);
    var out = '+7';
    if (d.length) out += ' ' + d.slice(0, 3);
    if (d.length > 3) out += ' ' + d.slice(3, 6);
    if (d.length > 6) out += ' ' + d.slice(6, 8);
    if (d.length > 8) out += ' ' + d.slice(8, 10);
    return out;
  }
  function phoneDigits(value) { return String(value).replace(/\D/g, ''); }

  function build() {
    var phone = textInput('apply-phone', 'tel', { autocomplete: 'tel', inputmode: 'tel', placeholder: '+7 700 000 00 00', maxlength: '18' });
    phone.name = 'phone';
    var email = textInput('apply-email', 'email', { autocomplete: 'email', inputmode: 'email', autocapitalize: 'none', spellcheck: 'false' });
    email.name = 'email';
    var org = textInput('apply-org', 'text', { autocomplete: 'organization', maxlength: '200' });
    org.name = 'organizationName';
    var trap = el('div', { 'class': 'apply-trap', 'aria-hidden': 'true' }, [
      el('label', { 'for': 'apply-website', text: 'Website' }),
      el('input', { id: 'apply-website', name: 'website', type: 'text', tabindex: '-1', autocomplete: 'off' })
    ]);
    var cards = el('fieldset', { 'class': 'apply-field' }, [
      el('legend', { text: TEXT.type }),
      el('div', { 'class': 'apply-cards' }, [
        el('label', { 'class': 'apply-card' }, [el('input', { type: 'radio', name: 'clientType', value: 'CAFE' }), el('span', { text: TEXT.cafe })]),
        el('label', { 'class': 'apply-card' }, [el('input', { type: 'radio', name: 'clientType', value: 'SUPPLIER' }), el('span', { text: TEXT.supplier })])
      ]),
      el('p', { 'class': 'apply-error', 'data-err': 'clientType', id: 'apply-type-err' })
    ]);
    status = el('p', { 'class': 'apply-status', role: 'status', 'aria-live': 'polite' });
    submit = el('button', { type: 'submit', 'class': 'btn btn-primary apply-submit' }, [el('span', { text: TEXT.send })]);
    form = el('form', { novalidate: '', autocomplete: 'on' }, [
      field('apply-phone', TEXT.phone, phone), field('apply-email', TEXT.email, email), field('apply-org', TEXT.org, org),
      cards, trap, el('p', { 'class': 'apply-consent', text: TEXT.consent }), status, submit
    ]);
    var close = el('button', { type: 'button', 'class': 'apply-close', 'aria-label': TEXT.close, text: '×' });
    var box = el('div', { 'class': 'apply-box' }, [
      close, el('h2', { id: 'apply-title', text: TEXT.title }), el('p', { 'class': 'apply-lead', text: TEXT.lead }), form
    ]);
    dialog = el('dialog', { 'class': 'apply-dialog', 'aria-labelledby': 'apply-title' }, [box]);
    document.body.appendChild(dialog);

    close.addEventListener('click', function () { dialog.close(); });
    // A click on the backdrop lands on the dialog element itself, not on its content.
    dialog.addEventListener('click', function (event) { if (event.target === dialog) dialog.close(); });
    dialog.addEventListener('close', onClose);
    dialog.addEventListener('cancel', function (event) { if (sending) event.preventDefault(); });
    phone.addEventListener('input', function () { phone.value = formatPhone(phone.value); });
    /* the code is shown before typing, so the first 7 of 701… is never taken for it */
    phone.addEventListener('focus', function () { if (!phone.value) phone.value = '+7 '; });
    phone.addEventListener('blur', function () { if (phoneDigits(phone.value).length < 2) phone.value = ''; });
    form.addEventListener('submit', onSubmit);
  }

  function setError(name, message) {
    var box = form.querySelector('[data-err="' + name + '"]');
    if (box) box.textContent = message || '';
    var input = form.querySelector('[name="' + name + '"]');
    if (input && input.type !== 'radio') {
      if (message) input.setAttribute('aria-invalid', 'true'); else input.removeAttribute('aria-invalid');
    }
  }
  function clearErrors() {
    ['phone', 'email', 'organizationName', 'clientType'].forEach(function (n) { setError(n, ''); });
    setStatus('', false);
  }
  function setStatus(text, isError) {
    status.textContent = text;
    status.classList.toggle('is-error', Boolean(isError));
  }

  function read() {
    var typeInput = form.querySelector('input[name="clientType"]:checked');
    return {
      phone: form.elements.phone.value.trim(),
      email: form.elements.email.value.trim(),
      organizationName: form.elements.organizationName.value.trim(),
      clientType: typeInput ? typeInput.value : '',
      website: form.elements.website.value
    };
  }

  function validate(values) {
    var errors = {};
    var digits = phoneDigits(values.phone);
    if (!/^7[67]\d{9}$/.test(digits)) errors.phone = TEXT.phoneBad;
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(values.email) || values.email.length > 254) errors.email = TEXT.emailBad;
    if (!values.organizationName || values.organizationName.length > 200) errors.organizationName = TEXT.orgBad;
    if (values.clientType !== 'CAFE' && values.clientType !== 'SUPPLIER') errors.clientType = TEXT.typeBad;
    return errors;
  }

  function sleep(ms) { return new Promise(function (resolve) { setTimeout(resolve, ms); }); }

  /* One attempt: CSRF, then POST. Returns {status, body} or throws on a network failure. */
  function attempt(payload) {
    return fetch('/api/auth/csrf', { credentials: 'same-origin', cache: 'no-store', headers: { Accept: 'application/json' } })
      .then(function (response) {
        if (!response.ok) return { status: response.status, body: null };
        return response.json().then(function (csrf) {
          var headers = { 'Content-Type': 'application/json', Accept: 'application/json' };
          headers[csrf.headerName || 'X-XSRF-TOKEN'] = csrf.token;
          return fetch('/api/public/applications', { method: 'POST', credentials: 'same-origin', headers: headers, body: JSON.stringify(payload) })
            .then(function (res) {
              return res.text().then(function (text) {
                var body = null;
                try { body = text ? JSON.parse(text) : null; } catch (e) { body = null; }
                return { status: res.status, body: body };
              });
            });
        });
      });
  }

  function isStarting(result) {
    return result.status === 502 || result.status === 503 || result.status === 504
      || (result.status === 429 && !(result.body && result.body.code));
  }

  function send(payload) {
    var started = Date.now();
    function loop() {
      return attempt(payload).then(function (result) {
        if (!isStarting(result)) return result;
        return again();
      }, function () { return again(); });
    }
    function again() {
      if (Date.now() - started >= WAIT_LIMIT_MS) return Promise.resolve({ status: -1, body: null });
      setStatus(TEXT.waking, false);
      return sleep(RETRY_PAUSE_MS).then(loop);
    }
    return loop();
  }

  function onSubmit(event) {
    event.preventDefault();
    if (sending) return;
    clearErrors();
    var values = read();
    var errors = validate(values);
    var names = Object.keys(errors);
    if (names.length) {
      names.forEach(function (name) { setError(name, errors[name]); });
      var first = form.querySelector('[aria-invalid="true"]') || form.querySelector('input[name="clientType"]');
      if (first) first.focus();
      return;
    }
    sending = true;
    submit.disabled = true;
    submit.firstChild.textContent = TEXT.sending;
    var payload = {
      phone: '+' + phoneDigits(values.phone), email: values.email, organizationName: values.organizationName,
      clientType: values.clientType
    };
    if (values.website) payload.website = values.website;
    send(payload).then(onResult, function () { onResult({ status: 0, body: null }); });
  }

  function onResult(result) {
    sending = false;
    submit.disabled = false;
    submit.firstChild.textContent = TEXT.send;
    if (result.status >= 200 && result.status < 300) return showDone();
    if (result.status === 429) return setStatus(TEXT.rate, true);
    if (result.status === 400 || result.status === 422) {
      var fields = (result.body && result.body.errors) || [];
      var shown = false;
      fields.forEach(function (item) {
        var name = item.field === 'organizationName' || item.field === 'phone' || item.field === 'email' || item.field === 'clientType' ? item.field : null;
        if (name) { setError(name, item.message || TEXT.invalid); shown = true; }
      });
      return setStatus(TEXT.invalid, !shown || true);
    }
    if (result.status === -1) return setStatus(TEXT.timeout, true);
    setStatus(TEXT.failed, true);
  }

  function showDone() {
    var box = dialog.querySelector('.apply-box');
    var closeBtn = box.querySelector('.apply-close');
    while (box.lastChild !== closeBtn) box.removeChild(box.lastChild);
    var done = el('div', { 'class': 'apply-done' }, [
      el('h2', { id: 'apply-title', text: TEXT.doneTitle, tabindex: '-1' }),
      el('p', { 'class': 'apply-lead', text: TEXT.doneText }),
      (function () { var b = el('button', { type: 'button', 'class': 'btn btn-primary' }, [el('span', { text: TEXT.close })]); b.addEventListener('click', function () { dialog.close(); }); return b; })()
    ]);
    box.appendChild(done);
    done.querySelector('h2').focus();
    form = null;
  }

  function onClose() {
    document.documentElement.classList.remove('apply-lock');
    var clean = location.pathname + location.search.replace(/([?&])apply=1(&|$)/, function (m, a, b) { return b ? a : ''; }).replace(/\?$/, '');
    if (location.hash === '#apply' || /[?&]apply=1/.test(location.search)) history.replaceState(null, '', clean);
    if (opener && opener.focus) opener.focus();
    // The form is rebuilt on the next open, so a finished application never shows stale input.
    if (!form) { dialog.remove(); dialog = null; }
  }

  function open(from) {
    if (!dialog) build();
    if (dialog.open) return;
    opener = from || document.activeElement;
    document.documentElement.classList.add('apply-lock');
    dialog.showModal();
    var first = form && form.querySelector('input');
    if (first) first.focus();
  }

  document.addEventListener('click', function (event) {
    var trigger = event.target.closest && event.target.closest('[data-apply]');
    if (trigger) { event.preventDefault(); open(trigger); }
  });

  function fromLocation() {
    if (location.hash === '#apply' || /[?&]apply=1(&|$)/.test(location.search)) open(null);
  }
  window.addEventListener('hashchange', fromLocation);
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', fromLocation); else fromLocation();

  // Wake a sleeping backend while the visitor reads (the answer is ignored).
  try { fetch('/api/auth/csrf', { credentials: 'same-origin', cache: 'no-store' }).catch(function () {}); } catch (e) { /* ignore */ }
})();
