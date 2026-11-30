'use strict';

// which page each role goes to (the role names are the ones stored in the database)
const PAGES = { CUSTOMER: '/customer/', MANAGER: '/manager/', DELIVERYMAN: '/deliveryman/', ADMIN: '/manager/' };

(async function () {
  if (getSession()) {
    try {
      const user = await DAO.UserDAO.currentSession();
      if (user && PAGES[user.role]) {
        setSession(user);
        location.replace(PAGES[user.role]);
        return;
      }
    } catch {
      // The login form remains available if the session check cannot reach the server.
    }
    sessionStorage.removeItem('groceryAccount');
  }

  const loginForm = $('#login-form');
  const registerForm = $('#register-form');

  for (const input of document.querySelectorAll('input[type="password"]')) {
    const wrapper = document.createElement('div');
    wrapper.className = 'password-field';
    input.before(wrapper);
    wrapper.append(input);

    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'password-toggle';
    button.setAttribute('aria-controls', input.id);
    const target = input.id === 'r-confirm' ? ' confirmation password' : ' password';
    button.setAttribute('aria-label', 'Show' + target);
    button.innerHTML = '<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><path d="M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6S2 12 2 12Z"/><circle cx="12" cy="12" r="2.6"/><path class="password-slash" d="M4 4l16 16"/></svg>';
    button.addEventListener('click', () => {
      const reveal = input.type === 'password';
      input.type = reveal ? 'text' : 'password';
      button.setAttribute('aria-label', (reveal ? 'Hide' : 'Show') + target);
      button.classList.toggle('is-visible', reveal);
    });
    wrapper.append(button);
  }

  // show one form and hide the other
  function show(which) {
    loginForm.classList.toggle('hidden', which !== 'login');
    registerForm.classList.toggle('hidden', which !== 'register');
    $('#subtitle').textContent = which === 'login' ? 'Log in to continue' : 'Create a customer account';
    $('#l-error').textContent = '';
    $('#r-error').textContent = '';
  }
  $('#to-register').onclick = () => { show('register'); $('#r-name').focus(); };
  $('#to-login').onclick = () => { show('login'); $('#l-user').focus(); };

  // ---------- LOG IN ----------
  loginForm.addEventListener('submit', async e => {
    e.preventDefault();
    const username = $('#l-user').value.trim();
    const password = $('#l-pass').value;

    if (!username || !password) {
      $('#l-error').textContent = 'Please enter username and password.';
      return;
    }
    const button = loginForm.querySelector('button[type="submit"]');
    if (button.disabled) return;
    const label = button.textContent;
    button.disabled = true;
    button.textContent = 'Signing in…';
    $('#l-error').textContent = '';
    let user;
    try {
      user = await DAO.UserDAO.authenticate(username, password);
    } catch (ex) {
      $('#l-error').textContent = ex.message;        // e.g. account disabled
      return;
    } finally {
      button.disabled = false;
      button.textContent = label;
    }
    if (!user) {
      $('#l-error').textContent = 'Wrong username or password.';
      return;
    }
    setSession(user);
    location.href = PAGES[user.role];
  });

  // ---------- REGISTER (customers only) ----------
  registerForm.addEventListener('submit', async e => {
    e.preventDefault();
    const err = $('#r-error');
    const name = $('#r-name').value.trim();
    const phone = $('#r-phone').value.trim();
    const address = $('#r-address').value.trim();
    const username = $('#r-user').value.trim();
    const pass = $('#r-pass').value;
    const confirm = $('#r-confirm').value;

    if (!name || !phone || !address || !username || !pass || !confirm) {
      err.textContent = 'Please fill in every field.'; return;
    }
    if (!/^\d{9,11}$/.test(phone)) {
      err.textContent = 'Phone must be 9-11 digits.'; return;
    }
    if (pass.length < 8) {
      err.textContent = 'Password must have at least 8 characters.'; return;
    }
    if (pass !== confirm) {
      err.textContent = 'Passwords do not match.'; return;
    }
    try {
      await DAO.UserDAO.insert({ name, phone, address, username, password: pass });
    } catch (ex) {
      err.textContent = ex.message;      // username or phone already used
      return;
    }
    show('login');
    $('#l-user').value = username;
    $('#l-pass').value = '';
    $('#l-error').innerHTML = '<span class="success-text">Account created. Please log in.</span>';
    $('#l-pass').focus();
  });
})();