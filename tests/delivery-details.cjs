const { chromium } = require('playwright');
const { join } = require('node:path');

const base = 'http://grocery-test.local';
const web = join(__dirname, '..', 'src', 'runtime', 'grocerystore-web-main');
const orders = [
  {
    id: 33, customerName: 'Demo customer', address: 'Demo address 1',
    dateTime: '2026-11-28 10:00:00', status: 'PENDING', total: 5,
    items: [{ name: 'Apples', qty: 2, unitPrice: 2.5 }]
  },
  {
    id: 41, customerName: 'Another demo customer', address: 'Demo address 2',
    dateTime: '2026-11-28 11:00:00', status: 'DELIVERED', total: 3,
    items: [{ name: 'Bread', qty: 1, unitPrice: 3 }]
  }
];

async function run() {
  const browser = await chromium.launch();
  try {
    const page = await browser.newPage();
    await page.addInitScript(() => {
      sessionStorage.setItem('groceryAccount', JSON.stringify({ role: 'DELIVERYMAN', name: 'Demo courier' }));
    });
    await page.route(base + '/**', async route => {
      const path = new URL(route.request().url()).pathname;
      if (path === '/api/deliveryman/orders') return route.fulfill({ json: orders });
      if (path === '/deliveryman/') return route.fulfill({ path: join(web, 'deliveryman.html') });
      if (/^\/(?:css|js)\/[\w.-]+$/.test(path)) return route.fulfill({ path: join(web, path.slice(1)) });
      return route.fulfill({ status: 404 });
    });
    await page.goto(base + '/deliveryman/');
    const details = page.locator('#details');
    await details.getByRole('heading', { name: 'Order CA000033' }).waitFor();
    await details.getByText('Apples', { exact: true }).waitFor();
    await page.getByRole('button', { name: 'CA000041' }).click();
    await details.getByRole('heading', { name: 'Order CA000041' }).waitFor();
    await details.getByText('Bread', { exact: true }).waitFor();
    console.log('Delivery order details appear automatically and follow the selected order.');
  } finally {
    await browser.close();
  }
}

run().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
