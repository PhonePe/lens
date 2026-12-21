// Shown to Wi-Fi visitors until the device owner sets a PIN; reloads once one exists.
const tryButton = document.getElementById('tryBtn');

async function isPinSet() {
  const response = await fetch('/api/auth/status');
  const status = await response.json();
  return status.pinSet === true;
}

tryButton.addEventListener('click', async (event) => {
  event.preventDefault();
  tryButton.textContent = '⏳ Checking…';
  try {
    if (await isPinSet()) {
      // The auth gate sends the visitor on to /login.
      window.location.href = '/';
    } else {
      tryButton.textContent = '❌ PIN still not set. Ask the owner to set it first.';
      setTimeout(() => { tryButton.textContent = '🔄 Try Again'; }, 3000);
    }
  } catch (_) {
    window.location.href = '/';
  }
});

setInterval(async () => {
  try {
    if (await isPinSet()) window.location.href = '/';
  } catch (_) {}
}, 5000);
