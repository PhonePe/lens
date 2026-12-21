import { test, expect } from '@playwright/test';

async function requireFeature(request, id) {
    const response = await request.get('/api/lens/features');
    expect(response.status()).toBe(200);
    const { features } = await response.json();
    test.skip(!features.some(feature => feature.id === id), `${id} is not registered by this app`);
    return features;
}

async function findCmpButton(page, canvas) {
    // Compose renders the button on a canvas without a DOM control.
    const bounds = await canvas.boundingBox();
    const image = (await page.screenshot({ scale: 'css' })).toString('base64');
    return page.evaluate(async ({ image, bounds }) => {
        const source = new Image();
        source.src = `data:image/png;base64,${image}`;
        await source.decode();
        const surface = document.createElement('canvas');
        surface.width = source.width;
        surface.height = source.height;
        const context = surface.getContext('2d');
        context.drawImage(source, 0, 0);
        const { data } = context.getImageData(0, 0, source.width, source.height);
        let best = null;
        const right = Math.min(source.width, Math.ceil(bounds.x + bounds.width));
        const bottom = Math.min(source.height, Math.ceil(bounds.y + bounds.height));
        for (let y = Math.ceil(bounds.y + 100); y < bottom; y++) {
            let start = -1;
            for (let x = Math.ceil(bounds.x); x < right; x++) {
                const index = (y * source.width + x) * 4;
                const green = Math.abs(data[index] - 76) <= 3 &&
                    Math.abs(data[index + 1] - 175) <= 3 &&
                    Math.abs(data[index + 2] - 80) <= 3;
                if (green && start < 0) start = x;
                if ((!green || x === right - 1) && start >= 0) {
                    const width = x - start;
                    if (width > 70 && (!best || width > best.width)) {
                        best = { x: start + width / 2, y, width };
                    }
                    start = -1;
                }
            }
        }
        return best;
    }, { image, bounds });
}

test.describe('App-owned samples', () => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');

    test('Lens demo increments its in-app counter once and retains it on reload', async ({ page, request }) => {
        await requireFeature(request, 'sample-counter');
        await page.goto('/');
        await page.locator('.home-feature-card[href="/section/sample-counter"]').click();
        const count = page.locator('main .stat-value');
        await expect(count).toHaveText(/^Clicks: \d+$/);
        const before = Number((await count.innerText()).split(': ')[1]);
        await page.getByRole('button', { name: 'Count a click' }).click();
        await expect(count).toHaveText(`Clicks: ${before + 1}`);
        await page.reload();
        await expect(count).toHaveText(`Clicks: ${before + 1}`);
    });

    test('web and Compose samples appear in registration order', async ({ request }) => {
        const features = await requireFeature(request, 'cmpsample');
        const customFeatureIds = features
            .filter(feature => feature.category === 'CUSTOM')
            .map(feature => feature.id);

        expect(customFeatureIds).toContain('websample');
        expect(customFeatureIds).toContain('cmpsample');
        expect(customFeatureIds.indexOf('cmpsample')).toBeGreaterThan(customFeatureIds.indexOf('websample'));
    });

    test('Web Sample button updates the app counter', async ({ page, request }) => {
        await requireFeature(request, 'websample');
        const info = await request.get('/api/websample/info');
        expect(info.status()).toBe(200);
        const before = await info.json();
        await page.goto('/section/websample');
        await expect(page.locator('h1')).toContainText('Web Sample');
        await expect(page.locator('#sampleClicks')).toHaveText(String(before.clicks));
        const click = page.waitForResponse(response =>
            response.url().endsWith('/api/websample/clicks') && response.request().method() === 'POST'
        );
        await page.getByRole('button', { name: /Count a click/ }).click();
        const response = await click;
        expect(response.status()).toBe(200);
        const after = await response.json();
        expect(after.clicks).toBe(before.clicks + 1);
        await expect(page.locator('#sampleClicks')).toHaveText(String(after.clicks));
    });

    test('CMP Sample canvas button updates the app counter', async ({ page, request }) => {
        await requireFeature(request, 'cmpsample');
        const webGL = await page.evaluate(() => Boolean(document.createElement('canvas').getContext('webgl2')));
        expect(webGL, 'CMP Sample needs WebGL 2. Use a supported browser, e.g. LENS_BROWSER_CHANNEL=msedge.').toBe(true);
        const info = await request.get('/api/cmpsample/info');
        expect(info.status()).toBe(200);
        const before = await info.json();
        const initialInfo = page.waitForResponse(response => response.url().endsWith('/api/cmpsample/info'));
        await page.goto('/section/cmpsample');
        expect((await initialInfo).ok()).toBe(true);
        const canvas = page.locator('canvas').first();
        await expect(canvas).toBeVisible();
        let button = null;
        await expect.poll(async () => {
            button = await findCmpButton(page, canvas);
            return button !== null;
        }, { timeout: 10000 }).toBe(true);
        const click = page.waitForResponse(response =>
            response.url().endsWith('/api/cmpsample/clicks') && response.request().method() === 'POST'
        );
        await page.mouse.click(button.x, button.y);
        const response = await click;
        expect(response.status()).toBe(200);
        expect((await response.json()).clicks).toBe(before.clicks + 1);
    });
});
