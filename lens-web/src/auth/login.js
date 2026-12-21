// PIN login page. Must match LensAuthManager.isValidPinFormat on the server.
const PIN_PATTERN = /^[0-9]{4,16}$/;

const pinInput = document.getElementById('pin');
const unlockButton = document.getElementById('btn');
let lockoutTimer = null;

// Only same-origin paths are allowed, so ?redirect= cannot send the user to another site.
function safeRedirect(target) {
  if (typeof target !== 'string' || !target.startsWith('/') ||
      target.startsWith('//') || target.startsWith('/\\')) {
    return '/';
  }
  try {
    const url = new URL(target, window.location.origin);
    return url.origin === window.location.origin ? url.pathname + url.search + url.hash : '/';
  } catch (_) {
    return '/';
  }
}

function syncDots() {
  const filled = pinInput.value.length;
  document.querySelectorAll('.dot').forEach((dot, i) => dot.classList.toggle('filled', i < filled));
}

function showAlert(type, message) {
  const el = document.getElementById(type === 'error' ? 'errDiv' : 'warnDiv');
  el.textContent = (type === 'error' ? '❌ ' : '⚠️ ') + message;
  el.classList.add('visible');
}

function hideAlerts() {
  document.getElementById('errDiv').classList.remove('visible');
  document.getElementById('warnDiv').classList.remove('visible');
}

function resetButton() {
  unlockButton.disabled = false;
  unlockButton.textContent = '🔓 Unlock';
}

function startLockout(seconds) {
  let remaining = seconds;
  unlockButton.disabled = true;
  clearInterval(lockoutTimer);
  showAlert('warn', 'Too many attempts. Try again in ' + remaining + ' seconds.');
  lockoutTimer = setInterval(() => {
    remaining--;
    if (remaining <= 0) {
      clearInterval(lockoutTimer);
      hideAlerts();
      resetButton();
      pinInput.focus();
      return;
    }
    showAlert('warn', 'Too many attempts. Try again in ' + remaining + ' second' + (remaining !== 1 ? 's.' : '.'));
  }, 1000);
}

async function doLogin() {
  const pin = pinInput.value.trim();
  if (!PIN_PATTERN.test(pin)) {
    showAlert('error', 'Enter your 4–16 digit PIN.');
    return;
  }
  unlockButton.disabled = true;
  unlockButton.textContent = '⏳ Verifying…';
  hideAlerts();
  try {
    const response = await fetch('/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: 'pin=' + encodeURIComponent(pin)
    });
    const data = await response.json().catch(() => null);
    if (response.ok) {
      unlockButton.textContent = '✅ Access granted!';
      const target = safeRedirect(new URLSearchParams(window.location.search).get('redirect'));
      setTimeout(() => { window.location.href = target; }, 350);
    } else if (response.status === 429) {
      const seconds = Number(data && data.lockoutSeconds);
      startLockout(Number.isFinite(seconds) && seconds > 0 ? seconds : 60);
    } else {
      showAlert('error', (data && data.error) || 'Wrong PIN. Please try again.');
      pinInput.value = '';
      syncDots();
      pinInput.focus();
      resetButton();
    }
  } catch (_) {
    showAlert('error', 'Connection error. Please try again.');
    resetButton();
  }
}

pinInput.addEventListener('input', syncDots);
pinInput.addEventListener('keydown', (event) => { if (event.key === 'Enter') doLogin(); });
unlockButton.addEventListener('click', doLogin);

fetch('/api/auth/status')
  .then(async (response) => {
    if (!response.ok) throw new Error('HTTP ' + response.status);
    const contentType = response.headers.get('content-type') || '';
    if (!contentType.includes('application/json')) throw new Error('Unexpected response type');
    return response.json();
  })
  .then((status) => {
    const seconds = Number(status && status.lockoutSeconds);
    if (status && status.lockedOut && Number.isFinite(seconds) && seconds > 0) startLockout(seconds);
  })
  .catch((error) => console.error('Could not load login lockout status:', error));
