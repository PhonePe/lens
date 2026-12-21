import { test, expect } from '@playwright/test';

const guide = new URL('../../docs/index.html#inside', import.meta.url).href;

test.use({ offline: true, reducedMotion: 'reduce' });

test('the guide only offers browser edits with Lens integrated', async ({ page }) => {
    await page.goto(guide);
    await page.getByRole('switch', { name: 'Lens integrated' }).click();
    await page.getByRole('radio', { name: /^ViewModel/ }).check();
    await expect(page.getByRole('switch', { name: 'Exploded view' })).toBeChecked();
    await expect(page.locator('#edit')).toBeHidden();

    await page.getByRole('button', { name: 'Show with Lens' }).click();
    const name = page.getByRole('textbox', { name: 'Set trailName to' });
    await expect(name).toBeFocused();
    await name.fill('Blue Ridge');
    await name.press('Enter');
    await expect(page.getByRole('radio', { name: 'ViewModel Blue Ridge' })).toBeChecked();
    await expect(page.locator('#trail-name')).toHaveText('Blue Ridge');
});

test('sample preference and cache changes can be reset together on a narrow screen', async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 780 });
    await page.goto(guide);
    await page.getByRole('combobox', { name: 'Set theme to' }).selectOption('Dark');
    await page.getByRole('button', { name: 'Apply change' }).click();
    await expect(page.locator('.moonlight').first()).toHaveCSS('opacity', '1');

    await page.getByRole('radio', { name: /^Cache/ }).check();
    await page.getByRole('button', { name: 'Remove file' }).click();
    await expect(page.locator('.landscape')).toHaveCSS('opacity', '0');
    await expect(page.getByRole('radio', { name: 'SharedPreferences Dark' })).toBeVisible();

    await page.getByRole('button', { name: 'Reset demo' }).click();
    await expect(page.locator('.landscape')).toHaveCSS('opacity', '1');
    await expect(page.locator('.moonlight').first()).toHaveCSS('opacity', '0');
    await expect(page.getByRole('radio', { name: 'SharedPreferences Light' })).toBeChecked();
});
