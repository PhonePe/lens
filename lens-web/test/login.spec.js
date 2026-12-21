import { test, expect } from '@playwright/test';

test('Login logs an unavailable lockout status response', async ({ page }) => {
    const errors = [];
    page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
    await page.route('**/api/auth/status', route => route.fulfill({
        status: 503,
        body: '<html>Unavailable</html>',
        contentType: 'text/html'
    }));
    await page.goto('/assets/auth/login.html');
    await expect.poll(() => errors.some(error => error.includes('Could not load login lockout status'))).toBeTruthy();
    await expect(page.locator('#btn')).toBeEnabled();
});

test('Login handles non-JSON authentication failures', async ({ page }) => {
    await page.route('**/api/auth/status', route => route.fulfill({ json: { lockedOut: false } }));
    await page.route('**/api/auth/login', route => route.fulfill({
        status: 401,
        body: 'Authentication unavailable',
        contentType: 'text/plain'
    }));
    await page.goto('/assets/auth/login.html');
    await page.locator('#pin').fill('1234');
    await page.locator('#btn').click();
    await expect(page.locator('#errDiv')).toContainText('Wrong PIN. Please try again.');
    await expect(page.locator('#btn')).toBeEnabled();
});
