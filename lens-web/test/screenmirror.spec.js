import { test, expect } from '@playwright/test';
import { screenMirrorMetadata, screenMirrorPng } from './screenmirror-fixture.mjs';

async function mockScreen(page) {
    await page.route('**/api/screen/metadata', route => route.fulfill({ json: screenMirrorMetadata }));
    await page.route('**/api/screen/capture', route => route.fulfill({ body: screenMirrorPng, contentType: 'image/png' }));
}

test('Screen Mirror bundle loads its empty state and navigation', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.goto('/section/screenmirror');
    await expect(page).toHaveURL(/\/web\/screenmirror\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Screen Mirror');
    await expect(page.locator('#emptyState')).toContainText('Ready to Capture');
    await expect(page.locator('#deviceInfoContent')).toHaveText('Capture a screenshot to see device information');
    for (const id of ['downloadBtn', 'toggleGridBtn', 'colorPickerBtn', 'gridSettingsBtn', 'zoomControls', 'captureStatus']) {
        await expect(page.locator(`#${id}`)).toBeHidden();
    }
    await expect(page.locator('#colorPickerPanel')).toBeHidden();
    await expect(page.locator('#gridSettingsPanel')).toBeHidden();
    for (const asset of ['css/layout.css', 'css/controls.css', 'js/screenmirror.js']) {
        expect((await request.get(`/web/screenmirror/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('Screen Mirror captures, zooms, configures the grid and picks colours', async ({ page, context }) => {
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    await mockScreen(page);
    await page.goto('/section/screenmirror');
    await page.locator('#captureBtn').click();
    await expect(page.locator('.sm-toast')).toHaveText('Screenshot captured!');
    await expect(page.locator('#captureStatus')).toContainText('Screenshot captured successfully');
    await expect(page.locator('#captureBtn')).toHaveText('📸 Capture Screenshot');
    const info = page.locator('#deviceInfoContent .sm-info-item value');
    await expect(info.nth(0)).toHaveText('540×1200');
    await expect(info.nth(1)).toHaveText('1.5x (240dpi)');
    await expect(info.nth(2)).toHaveText('360×800dp');
    for (const id of ['downloadBtn', 'toggleGridBtn', 'colorPickerBtn', 'gridSettingsBtn', 'zoomControls']) {
        await expect(page.locator(`#${id}`)).toBeVisible();
    }

    await page.locator('[data-zoom="50"]').click();
    await expect(page.locator('#deviceScreenshot')).toHaveCSS('width', '270px');
    await expect(info.nth(3)).toHaveText('50%');
    await page.locator('[data-zoom="100"]').click();
    await expect(page.locator('#deviceScreenshot')).toHaveCSS('width', '540px');
    await page.locator('[data-zoom="fit"]').click();
    await expect(page.locator('[data-zoom="fit"]')).toHaveClass(/active/);

    await page.locator('#gridSettingsBtn').click();
    await expect(page.locator('#gridSettingsPanel')).toBeVisible();
    await page.locator('#horizontalSpacingSlider').fill('24');
    await expect(page.locator('#horizontalSpacingValue')).toHaveText('24dp');
    await page.locator('#verticalSpacingSlider').fill('32');
    await expect(page.locator('#verticalSpacingValue')).toHaveText('32dp');
    const green = page.getByRole('button', { name: 'Green' });
    await expect(green).toHaveCSS('background-color', 'rgb(76, 175, 80)');
    await green.click();
    await expect(green).toHaveClass(/selected/);
    await expect(page.getByRole('button', { name: 'Red' })).not.toHaveClass(/selected/);
    await page.locator('#toggleVerticalLinesBtn').click();
    await expect(page.locator('#toggleVerticalLinesBtn')).not.toHaveClass(/active/);
    await page.locator('#toggleGridBtn').click();
    await expect(page.locator('#toggleGridBtn')).not.toHaveClass(/active/);
    await page.locator('#gridSettingsBtn').click();
    await expect(page.locator('#gridSettingsPanel')).toBeHidden();

    await page.locator('#colorPickerBtn').click();
    await expect(page.locator('#colorPickerPanel')).toBeVisible();
    const overlay = page.locator('#gridOverlay');
    const box = await overlay.boundingBox();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 4);
    await expect(page.locator('#colorHex')).toHaveText(/^#2196F3$/i);
    await expect(page.locator('#colorRgb')).toHaveText('33, 150, 243');
    await page.mouse.click(box.x + box.width / 2, box.y + box.height * 3 / 4);
    await expect(page.locator('#colorHex')).toHaveText(/^#4CAF50$/i);
    await expect(page.locator('.sm-toast')).toHaveText(/^Color #4CAF50 copied!$/i);
    expect((await page.evaluate(() => navigator.clipboard.readText())).toUpperCase()).toBe('#4CAF50');
    await page.locator('#rgbRow').click();
    await expect(page.locator('.sm-toast')).toHaveText('RGB color copied!');
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe('rgb(76, 175, 80)');
    await page.keyboard.press('Escape');
    await expect(page.locator('#colorPickerPanel')).toBeHidden();

    const download = page.waitForEvent('download');
    await page.locator('#downloadBtn').click();
    expect((await download).suggestedFilename()).toMatch(/^screenshot_\d+\.png$/);
});

test('Screen Mirror shows capture failures', async ({ page }) => {
    await page.route('**/api/screen/metadata', route => route.fulfill({ json: screenMirrorMetadata }));
    await page.route('**/api/screen/capture', route => route.fulfill({
        status: 503,
        json: { success: false, error: 'capture_unavailable' }
    }));
    await page.goto('/section/screenmirror');
    await page.locator('#captureBtn').click();
    await expect(page.locator('#screenshotContainer')).toContainText('Capture Failed');
    await expect(page.locator('#screenshotContainer')).toContainText('capture_unavailable');
    await expect(page.locator('#captureStatus .sm-status-dot')).toHaveClass(/error/);
    await expect(page.locator('#captureBtn')).toBeEnabled();
});

test('Screen Mirror renders capture errors as text', async ({ page }) => {
    await page.route('**/api/screen/metadata', route => route.fulfill({ json: screenMirrorMetadata }));
    await page.route('**/api/screen/capture', route => route.fulfill({
        status: 500,
        json: { success: false, error: '<b>capture error</b>' }
    }));
    await page.goto('/section/screenmirror');
    await page.locator('#captureBtn').click();
    await expect(page.locator('#screenshotContainer p')).toHaveText('<b>capture error</b>');
    await expect(page.locator('#screenshotContainer b')).toHaveCount(0);
});

test('Screen Mirror renders device metadata as text', async ({ page }) => {
    const metadata = { ...screenMirrorMetadata, density: '<img src=x onerror="window.__screenXss = true">' };
    await page.addInitScript(() => { window.__screenXss = false; });
    await page.route('**/api/screen/metadata', route => route.fulfill({ json: metadata }));
    await page.route('**/api/screen/capture', route => route.fulfill({ body: screenMirrorPng, contentType: 'image/png' }));
    await page.goto('/section/screenmirror');
    await page.locator('#captureBtn').click();
    await expect(page.locator('#deviceInfoContent')).toContainText(metadata.density);
    await expect(page.locator('#deviceInfoContent img')).toHaveCount(0);
    expect(await page.evaluate(() => window.__screenXss)).toBe(false);
});

test.describe('Android Screen Mirror', () => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');

    test('captures the Android screen and shows the styled zoom controls', async ({ page }) => {
        await page.goto('/section/screenmirror');
        await expect(page.locator('#emptyState')).toContainText('Ready to Capture');
        const capture = page.waitForResponse(response => response.url().includes('/api/screen/capture'));
        await page.locator('#captureBtn').click();
        const response = await capture;
        expect(response.status()).toBe(200);
        expect(response.headers()['content-type']).toContain('image/png');
        expect((await response.body()).subarray(0, 8).toString('hex')).toBe('89504e470d0a1a0a');
        const controls = page.locator('#zoomControls');
        await expect(controls).toBeVisible();
        await expect(controls).toHaveCSS('gap', '8px');
        await expect(controls).toHaveCSS('margin-top', '16px');
        await expect(controls).toHaveCSS('justify-content', 'center');
        await controls.locator('[data-zoom="50"]').click();
        await expect(controls.locator('[data-zoom="50"]')).toHaveClass(/active/);
        const metadata = await (await page.request.get('/api/screen/metadata')).json();
        await expect(page.locator('#deviceInfoContent .sm-info-item value').first())
            .toHaveText(`${metadata.widthPixels}×${metadata.heightPixels}`);
    });
});
