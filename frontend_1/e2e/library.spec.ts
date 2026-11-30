import { expect, test, type Page } from '@playwright/test';
import { join } from 'node:path';

const books = [
    'İstanbul Reading Atlas', 'The Quiet Stacks', 'Notes from the Reading Room',
    'A Field Guide to Archives', 'Designing Better Libraries', 'The Saturday Book Club'
];
const message = 'Reading-room hours';
const reply = 'The reading room opens at nine.';
let firstBookPath: string;

async function capture(page: Page, name: string) {
    const directory = process.env.TEST_SCREENSHOT_DIR;
    if (directory) {
        await page.evaluate(() => window.scrollTo(0, 0));
        await page.screenshot({ path: join(directory, name + '.jpg'), quality: 82, animations: 'disabled' });
    }
}

async function login(page: Page, account: 'Reader' | 'Other reader' | 'Administrator') {
    await page.getByRole('button', { name: 'Continue to sign in' }).click();
    await expect(page.getByRole('heading', { name: 'Library test identity' })).toBeVisible();
    await page.getByRole('button', { name: account, exact: true }).click();
    await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
}

async function openCatalogBook(page: Page, title: string) {
    await page.getByRole('link', { name: 'Catalog', exact: true }).click();
    await page.getByRole('link', { name: title, exact: true }).click();
    await expect(page.getByRole('heading', { name: title, exact: true })).toBeVisible();
}

async function signedStatus(page: Page, action: () => Promise<void>, method: string, route: string, status: number) {
    const response = page.waitForResponse(item =>
        new URL(item.url()).pathname === route && item.request().method() === method);
    await action();
    expect((await response).status()).toBe(status);
}

test.describe.configure({ mode: 'serial' });

test('admin creates catalog books, adjusts inventory, and deletes a disposable book', async ({ page }) => {
    await page.goto('/admin');
    await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    await login(page, 'Administrator');
    await expect(page.getByRole('heading', { name: 'Library administration' })).toBeVisible();

    for (const title of [...books, 'Temporary Stock Sample']) {
        await page.getByLabel('Title', { exact: true }).fill(title);
        await page.getByLabel('Author').fill('Fictional Demo Author');
        await page.getByLabel('Category').selectOption('FE');
        await page.getByLabel('Description').fill('A fictional guide to community collections and reading spaces, created for the demo catalog.');
        await page.getByLabel('Total copies').fill('2');
        await page.getByRole('button', { name: 'Add book' }).click();
        await expect(page.getByText('Book added to the catalog.')).toBeVisible();
        await expect(page.getByLabel('Title', { exact: true })).toHaveValue('');
    }

    await page.getByRole('link', { name: 'Inventory' }).click();
    const inventory = page.getByRole('listitem').filter({ hasText: books[0] });
    await inventory.getByRole('button', { name: 'Add a copy' }).click();
    await expect(inventory.getByText('3 available · 3 total')).toBeVisible();
    await inventory.getByRole('button', { name: 'Remove a copy' }).click();
    await expect(inventory.getByText('2 available · 2 total')).toBeVisible();

    const removable = page.getByRole('listitem').filter({ hasText: 'Temporary Stock Sample' });
    const deleteButton = removable.getByRole('button', { name: 'Delete book' });
    await deleteButton.click();
    await expect(page.getByRole('button', { name: 'Cancel' })).toBeFocused();
    await page.keyboard.press('Escape');
    await expect(deleteButton).toBeFocused();
    await deleteButton.click();
    await page.getByRole('button', { name: 'Delete permanently' }).click();
    await expect(removable).toHaveCount(0);
    await capture(page, 'administration');
});

test('anonymous desktop and mobile browse, search, read details, and reach the sign-in boundary', async ({ page }) => {
    for (const width of [1440, 390]) {
        await page.setViewportSize({ width, height: 900 });
        const home = await page.goto('/home');
        expect(home?.headers()['content-security-policy']).toContain("frame-ancestors 'none'");
        expect(home?.headers()['x-content-type-options']).toBe('nosniff');
        await page.keyboard.press('Tab');
        await expect(page.getByRole('link', { name: 'Skip to content' })).toBeFocused();
        await page.keyboard.press('Enter');
        await expect(page.getByRole('main')).toBeFocused();
        if (width === 1440) {
            await expect(page.getByRole('link', { name: books[0], exact: true })).toBeVisible();
            await capture(page, 'home');
        }
        await page.getByRole('link', { name: 'Explore the catalog' }).click();
        await expect(page.getByText('6 books', { exact: true })).toBeVisible();
        if (width === 1440) await capture(page, 'catalog');
        await page.getByRole('searchbox', { name: 'Book title' }).fill(books[0]);
        await page.getByRole('combobox', { name: 'Category' }).selectOption('FE');
        await expect(page.getByText('1 book', { exact: true })).toBeVisible();
        await page.getByRole('link', { name: books[0], exact: true }).click();
        await expect(page.getByRole('heading', { name: books[0] })).toBeVisible();
        expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(width);
        await expect(page.getByRole('link', { name: 'Sign in to borrow or rate' })).toBeVisible();
        await capture(page, width === 390 ? 'mobile' : 'book-details');
        firstBookPath = new URL(page.url()).pathname;
        await page.getByRole('link', { name: 'Sign in to borrow or rate' }).click();
        await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    }
    const result = await page.evaluate(async () => {
        const response = await fetch('/api/histories/secure/mine');
        const diagnostic = await fetch('/actuator/env');
        return [response.status, diagnostic.status];
    });
    expect(result).toEqual([401, 404]);
});

test('reader borrows five books, renews, returns, checks history, rates and sends a message', async ({ page }) => {
    await page.goto('/shelf');
    await login(page, 'Reader');
    await expect(page.getByRole('heading', { name: 'My shelf' })).toBeVisible();

    for (const title of books.slice(0, 5)) {
        await openCatalogBook(page, title);
        await page.getByRole('button', { name: 'Checkout' }).click();
        await expect(page.getByRole('link', { name: 'View your loan' })).toBeVisible();
    }
    await openCatalogBook(page, books[5]);
    await expect(page.getByText('Too many books checked out.')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Checkout' })).toHaveCount(0);

    await page.getByRole('link', { name: 'My shelf' }).click();
    const loan = page.getByRole('article').filter({ hasText: books[0] });
    await expect(loan).toBeVisible();
    await capture(page, 'bookshelf');
    await loan.getByRole('button', { name: 'Renew loan' }).click();
    await expect(page.getByText('Loan renewed.')).toBeVisible();
    await loan.getByRole('button', { name: 'Return book' }).click();
    await expect(page.getByText('Book returned.')).toBeVisible();
    await expect(loan).toHaveCount(0);
    await page.getByRole('link', { name: 'Borrowing history' }).click();
    await expect(page.getByRole('heading', { name: books[0] })).toBeVisible();

    await openCatalogBook(page, books[0]);
    await page.getByLabel('Rating out of 5').selectOption('5');
    await page.getByLabel('Private notes (optional)').fill('E2E private text');
    await page.getByRole('button', { name: 'Submit rating' }).click();
    await expect(page.getByText('Thank you for your review.')).toBeVisible();
    await expect(page.getByText('5.00 / 5')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Submit rating' })).toHaveCount(0);

    await page.getByRole('link', { name: 'Messages', exact: true }).click();
    await page.getByLabel('Subject').fill(message);
    await page.getByLabel('Message', { exact: true }).fill('When does the reading room open?');
    await page.getByRole('button', { name: 'Send message' }).click();
    await expect(page.getByRole('heading', { name: message })).toBeVisible();

    // A regular user sees the application's access boundary on a protected route.
    await page.getByRole('link', { name: 'Administration' }).count().then(count => expect(count).toBe(0));
    await page.getByRole('button', { name: 'Sign out' }).click();
    await expect(page.getByRole('link', { name: 'Sign in', exact: true })).toBeVisible();
    await page.goto('/admin');
    await login(page, 'Reader');
    await expect(page.getByRole('heading', { name: 'Access denied' })).toBeVisible();

    // An already-authorized reader cannot replay the completed rating or use the admin queue.
    // Reuse the browser's credential from its own legitimate checkout status request.
    const tokenRequest = page.waitForRequest(request =>
        new URL(request.url()).pathname === '/api/reviews/secure/user/book');
    await openCatalogBook(page, books[0]);
    const authorization = (await (await tokenRequest).allHeaders()).authorization;
    await expect(page.getByText('Thank you for your review.')).toBeVisible();
    expect(await page.evaluate(async ({ authorization, id }) => {
        const review = await fetch('/api/reviews/secure', {
            method: 'POST', headers: { Authorization: authorization, 'Content-Type': 'application/json' },
            body: JSON.stringify({ bookId: id, rating: 4 }),
        });
        const queue = await fetch('/api/messages/secure/admin/queue', { headers: { Authorization: authorization } });
        return [review.status, queue.status];
    }, { authorization, id: Number(firstBookPath.split('/').at(-1)) })).toEqual([409, 403]);

    // Change subjects in the same browser context.
    await page.getByRole('link', { name: 'Messages', exact: true }).click();
    await expect(page.getByRole('heading', { name: message })).toBeVisible();
    await page.getByRole('button', { name: 'Sign out' }).click();
    await expect(page.getByRole('heading', { name: message })).toHaveCount(0);
    await page.goto('/messages');
    await login(page, 'Other reader');
    await expect(page.getByText('You haven’t sent any messages.')).toBeVisible();
    await expect(page.getByRole('heading', { name: message })).toHaveCount(0);
    await page.getByRole('link', { name: 'My shelf' }).click();
    await expect(page.getByText('You have no active loans.')).toBeVisible();
    await page.getByRole('link', { name: 'Borrowing history' }).click();
    await expect(page.getByText('You have no borrowing history yet.')).toBeVisible();
});

test('admin replies once and the original reader sees the response', async ({ page }) => {
    await page.goto('/admin?view=queue');
    await login(page, 'Administrator');
    const entry = page.getByRole('listitem').filter({ hasText: message });
    await entry.getByLabel('Reply').fill(reply);
    await signedStatus(page, () => entry.getByRole('button', { name: 'Send reply and close' }).click(),
        'PUT', '/api/messages/secure/admin/message', 200);
    await expect(page.getByText('Reply sent and message closed.')).toBeVisible();
    await expect(entry).toHaveCount(0);
    await page.getByRole('button', { name: 'Sign out' }).click();
    await expect(page.getByRole('link', { name: 'Sign in', exact: true })).toBeVisible();
    await page.goto('/messages');
    await login(page, 'Reader');
    await expect(page.getByText(reply)).toBeVisible();
    await expect(page.getByText('Answered', { exact: true })).toBeVisible();
});
