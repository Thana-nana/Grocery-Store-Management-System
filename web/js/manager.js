'use strict';

const me = requireRole('MANAGER', 'ADMIN');
let tab = 'products';
let productIdDescending = false;
let renderVersion = 0;
let ordersRefreshRunning = false;
let products = [], categories = [], orders = [];
let reportFrom = '', reportTo = '';       // date range of the sales report ('' = no limit)

function init() {
  if (!me) return;
  $('#who').innerHTML = icon('user') + esc(me.name);
  $('#logout').onclick = logout;
  $$('#tabs .tab').forEach(button => button.onclick = () => {
    if (button.dataset.tab === tab) return;
    tab = button.dataset.tab;
    render('navigate');
  });
  render('navigate');
  setInterval(async () => {
    if (tab !== 'orders' || document.hidden || loading || ordersRefreshRunning) return;
    ordersRefreshRunning = true;
    try {
      await render('poll');
    } finally {
      ordersRefreshRunning = false;
    }
  }, 5000);
}

let loading = false;
const resources = new Map();
const loadResource = {
  catalog: () => DAO.ProductDAO.findManagerCatalog(),
  categories: () => DAO.ProductDAO.findCategories(),
  orders: () => DAO.OrderDAO.findAll()
};
const needed = {
  products: ['catalog', 'categories'], categories: ['categories'], stock: ['catalog'],
  orders: ['orders'], report: ['orders', 'catalog']
};

function fresh(entry) {
  return entry && entry.value !== undefined && Date.now() - entry.updated < 5000;
}

function readResource(key) {
  let entry = resources.get(key);
  if (!entry) {
    entry = {};
    resources.set(key, entry);
  }
  if (fresh(entry)) return entry.value;
  if (!entry.pending) {
    entry.pending = loadResource[key]().then(value => {
      entry.value = value;
      entry.updated = Date.now();
      return value;
    }).finally(() => { entry.pending = null; });
  }
  return entry.pending;
}

async function render(reason = 'mutation') {
  const selectedTab = tab;
  const version = ++renderVersion;
  if (reason === 'mutation') resources.clear();
  if (reason === 'poll') resources.delete('orders');
  const keys = needed[selectedTab];
  loading = true;
  $$('#tabs .tab').forEach(b => b.classList.toggle('active', b.dataset.tab === selectedTab));
  try {
    if (reason === 'navigate' && !keys.every(key => fresh(resources.get(key)))) {
      const status = document.createElement('p');
      status.setAttribute('role', 'status');
      status.textContent = 'Loading ' + (selectedTab === 'report' ? 'sales report' : selectedTab) + '…';
      $('#content').replaceChildren(status);
    }
    await Promise.all(keys.map(readResource));
    if (version !== renderVersion) return;
    if (keys.includes('catalog')) {
      const catalog = resources.get('catalog').value;
      products = selectedTab === 'report' ? catalog : catalog.filter(product => product.active);
    }
    if (keys.includes('categories')) categories = resources.get('categories').value;
    if (keys.includes('orders')) orders = resources.get('orders').value;
    const draw = { products: renderProducts, categories: renderCategories, stock: renderStock,
      orders: renderOrders, report: renderReport };
    draw[selectedTab]();
  } catch (error) {
    if (version !== renderVersion) return;
    if (error.status === 401) {
      sessionStorage.removeItem('groceryAccount');
      location.replace('/');
      return;
    }
    const message = document.createElement('p');
    message.className = 'error-text';
    message.setAttribute('role', 'alert');
    message.textContent = error.message;
    const retry = document.createElement('button');
    retry.type = 'button';
    retry.className = 'btn secondary';
    retry.textContent = 'Retry';
    retry.onclick = () => render('navigate');
    $('#content').replaceChildren(message, retry);
  } finally {
    if (version === renderVersion) loading = false;
  }
}

// =================== TAB 1: PRODUCTS ===================
function renderProducts() {
  $('#content').innerHTML =
    '<div class="section-title">Products</div>' +
    '<div class="table-wrap"><table><thead><tr><th aria-sort="' + (productIdDescending ? 'descending' : 'ascending') + '">' +
    '<button type="button" id="sort-products-id" aria-label="Sort products by ID">ID ' + (productIdDescending ? '↓' : '↑') +
    '</button></th><th>Name</th><th>Category</th><th class="num">Price</th><th class="num">Quantity</th><th>Expires</th><th></th></tr></thead><tbody>' +
    ([...products].sort((a, b) => productIdDescending ? b.id - a.id : a.id - b.id).map(p =>
      '<tr><td>' + p.id + '</td><td>' +
      (p.image ? '<img class="thumb" src="' + esc(p.image) + '" alt="" loading="lazy">' : '') +
      esc(p.name) + '</td><td>' + esc(p.category) + '</td>' +
      '<td class="num">' + money(p.price) + '</td><td class="num">' + p.quantity + '</td>' +
      '<td>' + esc(p.expirationDate || 'Never') + '</td>' +
      '<td><button class="btn secondary small" data-edit="' + p.id + '">Edit</button> ' +
      '<button class="btn danger small" data-del="' + p.id + '">Delete</button></td></tr>').join('')
      || '<tr><td colspan="7" class="empty">No products yet.</td></tr>') +
    '</tbody></table></div>' +
    '<div class="form-row"><button class="btn primary" id="add-product">+ Add product</button></div>';

  $('#add-product').onclick = () => productForm(null);
  const sortButton = $('#sort-products-id');
  Object.assign(sortButton.style, {
    background: 'transparent', border: '0', padding: '0', color: 'inherit',
    font: 'inherit', cursor: 'pointer'
  });
  sortButton.onclick = () => {
    productIdDescending = !productIdDescending;
    renderProducts();
    $('#sort-products-id').focus();
  };
  $$('[data-edit]').forEach(b => b.onclick = () => productForm(products.find(p => p.id === Number(b.dataset.edit))));
  bindDeleteButtons();
}

function bindDeleteButtons() {
  $$('[data-del]').forEach(b => b.onclick = async () => {
    const p = products.find(x => x.id === Number(b.dataset.del));
    if (!p || !await confirmDialog('Remove "' + p.name + '" from the active product list? Past orders will keep this product.',
        'Delete product', 'Delete')) return;
    b.disabled = true;
    try {
      await DAO.ProductDAO.delete(p.id);
      toast('Product removed from the active product list.', 'success');
      render();
    } catch (error) {
      toast(error.message, 'error');
      b.disabled = false;
    }
  });
}

// one dialog used for both Add (p = null) and Edit (p = the product)
function productForm(p) {
  const wrap = document.createElement('div');
  wrap.className = 'product-editor';
  const options = categories.map(c =>
    '<option value="' + c.id + '"' + (p && p.categoryId === c.id ? ' selected' : '') + '>' + esc(c.name) + '</option>').join('');
  wrap.innerHTML =
    '<h3>' + (p ? 'Edit product' : 'Add product') + '</h3>' +
    '<div class="product-editor-fields">' +
    '<div class="field"><label>Name</label><input id="f-name" value="' + esc(p ? p.name : '') + '"></div>' +
    '<div class="field"><label>Category</label><select id="f-cat">' + options + '</select></div>' +
    '<div class="field"><label>Price</label><input id="f-price" type="number" min="0" step="0.01" value="' + (p ? p.price : '') + '"></div>' +
    '<div class="field"><label>Quantity in stock</label><input id="f-qty" type="number" min="0" step="1" value="' + (p ? p.quantity : '') + '"' + (p ? ' readonly' : '') + '></div>' +
    '<div class="field"><label>Low-stock threshold</label><input id="f-low" type="number" min="0" step="1" value="' + (p ? p.lowStockThreshold : 10) + '"></div>' +
    (p ? '' : '<div class="field"><label>Expiration date of initial lot</label><input id="f-exp" type="date"></div>') +
    '<div class="field"><label for="f-photo">Photo (optional)</label>' +
      '<input id="f-photo" type="file" accept="image/jpeg,image/png,image/webp">' +
      '<img class="photo-preview hidden" id="f-preview" alt="Product photo preview">' +
      '<button type="button" class="btn secondary small hidden" id="f-remove-photo">Remove photo</button></div>' +
    '</div><div class="product-editor-footer">' +
    '<div class="error-text" id="f-err" role="status"></div>' +
    '<div class="modal-actions"><button class="btn secondary" id="f-cancel">Cancel</button><button class="btn primary" id="f-save">Save</button></div></div>';
  const modal = openModal(wrap);
  modal.card.classList.add('product-editor-modal');
  Object.assign(modal.card.style, {
    display: 'flex', flexDirection: 'column', maxHeight: 'calc(100dvh - 32px)'
  });
  Object.assign(wrap.style, { display: 'flex', flexDirection: 'column', minHeight: '0' });
  Object.assign($('.product-editor-fields', wrap).style, { minHeight: '0', overflowY: 'auto' });
  $('.product-editor-footer', wrap).style.flexShrink = '0';
  $('.modal-actions', wrap).style.position = 'static';
  $('#f-cancel', wrap).onclick = () => modal.close();
  let image;
  let readingPhoto = false;
  {
    const input = $('#f-photo', wrap);
    const preview = $('#f-preview', wrap);
    const remove = $('#f-remove-photo', wrap);
    const errorBox = $('#f-err', wrap);
    let generation = 0;
    const showPhoto = value => {
      if (value) preview.src = value;
      else preview.removeAttribute('src');
      preview.classList.toggle('hidden', !value);
      remove.classList.toggle('hidden', !value);
    };
    showPhoto(p?.image);
    input.onchange = async () => {
      const file = input.files[0];
      if (!file) return;
      const selection = ++generation;
      readingPhoto = true;
      errorBox.textContent = '';
      try {
        const resized = await resizeProductPhoto(file);
        if (selection !== generation) return;
        image = resized;
        showPhoto(image);
      } catch (error) {
        if (selection === generation) {
          errorBox.textContent = error.message;
          input.value = '';
        }
      } finally {
        if (selection === generation) readingPhoto = false;
      }
    };
    remove.onclick = () => {
      generation++;
      readingPhoto = false;
      image = '';
      input.value = '';
      errorBox.textContent = '';
      showPhoto(null);
    };
  }
  $('#f-save', wrap).onclick = async () => {
    if (readingPhoto) {
      $('#f-err', wrap).textContent = 'Wait until the photo preview is ready.';
      return;
    }
    const name = $('#f-name', wrap).value.trim();
    const categoryId = Number($('#f-cat', wrap).value);
    const priceText = $('#f-price', wrap).value.trim();
    const price = Number(priceText);
    const quantity = Number($('#f-qty', wrap).value);
    const lowStockThreshold = Number($('#f-low', wrap).value);
    const expirationDate = $('#f-exp', wrap)?.value || null;
    const err = $('#f-err', wrap);
    if (!name) { err.textContent = 'Name is required.'; return; }
    if (!categoryId) { err.textContent = 'Create a category first.'; return; }
    if (priceText === '' || !(price >= 0)) { err.textContent = 'Price must be 0 or more.'; return; }
    if (!Number.isInteger(quantity) || quantity < 0) { err.textContent = 'Quantity must be a whole number, 0 or more.'; return; }
    if (!Number.isInteger(lowStockThreshold) || lowStockThreshold < 0) { err.textContent = 'Threshold must be a whole number, 0 or more.'; return; }
    const data = { name, categoryId, price: Math.round(price * 100) / 100, quantity, lowStockThreshold, expirationDate, image };
    const save = $('#f-save', wrap);
    if (save.disabled) return;
    save.disabled = true;
    err.textContent = '';

    try {
      if (p) await DAO.ProductDAO.update({ id: p.id, ...data });
      else await DAO.ProductDAO.insert(data);
    } catch (error) {
      err.textContent = error.message;
      return;
    } finally {
      save.disabled = false;
    }

    modal.close();
    toast('Product saved.', 'success');
    render();
  };
}

async function resizeProductPhoto(file) {
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
    throw new Error('Choose a JPG, PNG, or WebP image.');
  }
  if (file.size > 10 * 1024 * 1024) throw new Error('Choose an image smaller than 10 MB.');
  let bitmap;
  try {
    bitmap = await createImageBitmap(file);
  } catch {
    throw new Error('Could not read that image.');
  }
  try {
    const limit = 400;
    const scale = Math.min(1, limit / Math.max(bitmap.width, bitmap.height));
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(bitmap.width * scale));
    canvas.height = Math.max(1, Math.round(bitmap.height * scale));
    const context = canvas.getContext('2d');
    context.fillStyle = '#fff';
    context.fillRect(0, 0, canvas.width, canvas.height);
    context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
    return canvas.toDataURL('image/jpeg', 0.8);
  } finally {
    bitmap.close();
  }
}

// =================== TAB 2: CATEGORIES ===================
function renderCategories() {
  $('#content').innerHTML =
    '<div class="section-title">Categories</div>' +
    '<div class="table-wrap"><table><thead><tr><th>Name</th><th>Description</th><th class="num">Products</th><th></th></tr></thead><tbody>' +
    (categories.map(c =>
      '<tr><td>' + esc(c.name) + '</td><td>' + esc(c.description) + '</td>' +
      '<td class="num">' + c.productCount + '</td>' +
      '<td><button class="btn danger small" data-cdel="' + c.id + '">Delete</button></td></tr>').join('')
      || '<tr><td colspan="4" class="empty">No categories.</td></tr>') +
    '</tbody></table></div>' +
    '<div class="card" style="margin-top:16px"><div class="section-title">Add category</div>' +
    '<form id="category-form" class="form-row" style="margin-top:0">' +
      '<div class="field"><label for="c-name">Name</label><input id="c-name" maxlength="100" required></div>' +
      '<div class="field"><label for="c-desc">Description</label><input id="c-desc" maxlength="255"></div>' +
      '<button type="submit" class="btn primary" id="c-add">Add</button></form>' +
    '<div class="error-text" id="c-err" role="alert"></div></div>';

  $('#category-form').onsubmit = async event => {
    event.preventDefault();
    const add = $('#c-add');
    if (add.disabled) return;
    const errorBox = $('#c-err');
    const name = $('#c-name').value.trim();
    const description = $('#c-desc').value.trim();
    if (!name) { errorBox.textContent = 'Category name is required.'; return; }
    errorBox.textContent = '';
    add.disabled = true;
    try {
      await DAO.ProductDAO.insertCategory({ name, description });
      toast('Category added.', 'success');
      render();
    } catch (error) {
      errorBox.textContent = error.message;
    } finally {
      add.disabled = false;
    }
  };
  $$('[data-cdel]').forEach(b => b.onclick = async () => {
    const c = categories.find(x => x.id === Number(b.dataset.cdel));
    if (c) deleteCategoryForm(c);
  });
}

function deleteCategoryForm(category) {
  const needsDestination = category.productCount > 0;
  const alternatives = categories.filter(c => c.id !== category.id);
  const chooseExisting = needsDestination && alternatives.length > 0;
  const options = alternatives.map(c =>
    '<option value="' + c.id + '">' + esc(c.name) + '</option>').join('');
  const form = document.createElement('form');
  form.innerHTML =
    '<h3>Delete ' + esc(category.name) + '?</h3>' +
    (needsDestination ? '<p>Move ' + category.productCount + (category.productCount === 1 ? ' product' : ' products') +
      ' before deleting this category.</p>' : '') +
    (chooseExisting ? '<div class="field"><label for="category-target">Move to</label>' +
      '<select id="category-target" required><option value="">Select a category</option>' + options + '</select></div>'
      : needsDestination ? '<div class="field"><label for="category-target">New category name</label>' +
        '<input id="category-target" maxlength="100" required></div>' : '') +
    '<div class="error-text" id="delete-category-error" role="alert"></div>' +
    '<div class="modal-actions"><button type="button" class="btn secondary" id="cancel-category-delete">Cancel</button>' +
    '<button type="submit" class="btn danger" id="confirm-category-delete">' +
    (needsDestination ? 'Move and delete' : 'Delete') + '</button></div>';

  const modal = openModal(form);
  $('#cancel-category-delete', form).onclick = () => modal.close();
  form.onsubmit = async event => {
    event.preventDefault();
    const button = $('#confirm-category-delete', form);
    if (button.disabled) return;
    const errorBox = $('#delete-category-error', form);
    const target = $('#category-target', form)?.value.trim();
    if (needsDestination && !target) {
      errorBox.textContent = 'Enter a replacement category.';
      return;
    }
    const replacement = chooseExisting ? { replacementId: Number(target) }
      : needsDestination ? { replacementName: target } : {};
    button.disabled = true;
    errorBox.textContent = '';
    try {
      await DAO.ProductDAO.deleteCategory(category.id, replacement);
      modal.close();
      toast('Category deleted.', 'success');
      render();
    } catch (error) {
      if (error.status === 404 || (error.status === 409 && !needsDestination)) {
        modal.close();
        toast(error.message, 'error');
        render();
      } else {
        errorBox.textContent = error.message;
      }
    } finally {
      button.disabled = false;
    }
  };
}

// =================== TAB 3: STOCK ===================
function formatStockDate(isoDate, fallback) {
  return isoDate ? isoDate.split('-').reverse().join('/') : fallback;
}

function lotExpiryLabel(lot) {
  const days = lot.daysUntilExpiry;
  return {
    EXPIRED: ['Expired', 'low'],
    EXPIRES_TODAY: ['Expires today', 'soon'],
    EXPIRING_SOON: ['Expiring soon (' + days + (days === 1 ? ' day)' : ' days)'), 'soon'],
    WITHIN_DATE: ['OK', 'ok'],
    NO_EXPIRY: ['No expiry', 'ok']
  }[lot.expiryStatus] || ['Unavailable', ''];
}

function discardLotButton(productId, lot) {
  return lot && lot.quantity > 0
    ? '<button class="btn danger small" data-discard="' + lot.id + '" data-product="' + productId + '">Discard lot</button>'
    : '';
}

function renderStock() {
  const lots = products.flatMap(product => product.batches || []).filter(lot => lot.quantity > 0);
  const lowCount = products.filter(product => product.quantity <= product.lowStockThreshold).length;
  const soonCount = lots.filter(lot => ['EXPIRING_SOON', 'EXPIRES_TODAY'].includes(lot.expiryStatus)).length;
  const expiredCount = lots.filter(lot => lot.expiryStatus === 'EXPIRED').length;

  $('#content').innerHTML =
    '<div class="section-title">Stock monitoring</div>' +
    '<div class="stats">' +
      '<div class="stat"><div class="muted">Low stock items</div><div class="stat-value">' + lowCount + '</div></div>' +
      '<div class="stat"><div class="muted">Lots expiring within 7 days</div><div class="stat-value">' + soonCount + '</div></div>' +
      '<div class="stat"><div class="muted">Expired lots</div><div class="stat-value">' + expiredCount + '</div></div>' +
    '</div>' +
    '<div class="table-wrap"><table class="stock-table"><thead><tr><th>Name</th><th class="num">Quantity</th><th class="num">Low-stock at</th><th>Expires</th><th>Last restocked</th><th>Status</th><th>Product actions</th><th>Lot actions</th></tr></thead>' +
    (products.map(p => {
      const lots = [...(p.batches || [])].filter(lot => lot.quantity > 0).sort((a, b) => a.id - b.id);
      const low = p.quantity <= p.lowStockThreshold;
      const actions = '<button class="btn primary small" data-restock="' + p.id + '">Restock</button> ' +
        '<button class="btn danger small" data-del="' + p.id + '">Delete</button>';
      const rows = lots.length ? lots : [null];
      const cells = rows.map((lot, index) => {
        const first = index === 0;
        const [label, badge] = lot ? lotExpiryLabel(lot) : ['No stock', 'ok'];
        const lowWarning = first && low ? '<span class="badge low">Low stock</span> ' : '';
        const rowClass = badge === 'low' || (first && low) ? 'row-low'
          : badge === 'soon' ? 'row-soon' : '';
        return '<tr class="' + rowClass + '">' +
          '<td>' + (first ? '<b>' + esc(p.name) + '</b>'
            : '<span class="stock-lot-branch" aria-hidden="true"></span>'
              + '<span class="stock-lot-label">Another lot of ' + esc(p.name) + '</span>') + '</td>' +
          '<td class="num"><b>' + (lot?.quantity ?? 0) + '</b></td>' +
          '<td class="num">' + (first ? p.lowStockThreshold : '') + '</td>' +
          '<td>' + esc(lot ? formatStockDate(lot.expirationDate, 'Never') : '—') + '</td>' +
          '<td>' + esc(formatStockDate(lot?.restockDate, '—')) + '</td>' +
          '<td>' + lowWarning + '<span class="badge ' + badge + '">' + esc(label) + '</span></td>' +
          '<td class="stock-actions">' + (first ? actions : '') + '</td>' +
          '<td class="stock-actions">' + discardLotButton(p.id, lot) + '</td></tr>';
      }).join('');
      return '<tbody>' + cells + '</tbody>';
    }).join('') || '<tbody><tr><td colspan="8" class="empty">No products yet.</td></tr></tbody>') +
    '</table></div>';

  bindDeleteButtons();
  $$('[data-restock]').forEach(b => b.onclick = () => restockForm(products.find(p => p.id === Number(b.dataset.restock))));
  $$('[data-discard]').forEach(b => b.onclick = async () => {
    if (!await confirmDialog('Remove this lot from stock?', 'Discard lot', 'Discard lot')) return;
    b.disabled = true;
    try {
      await DAO.ProductDAO.discardBatch(Number(b.dataset.product), Number(b.dataset.discard));
      toast('Lot removed.', 'success');
      render();
    } catch (error) {
      toast(error.message, 'error');
      b.disabled = false;
    }
  });
}

function restockForm(p) {
  const wrap = document.createElement('div');
  wrap.innerHTML =
    '<h3>Restock ' + esc(p.name) + '</h3>' +
    '<p>Sellable stock: ' + p.quantity + '</p>' +
    '<div class="field"><label for="r-exp">Expiration date of new lot (leave empty if it never expires)</label><input id="r-exp" type="date"></div>' +
    '<div class="field"><label>Units to add</label><input id="r-qty" type="number" min="1" step="1" value="10"></div>' +
    '<div class="error-text" id="r-err"></div>' +
    '<div class="modal-actions"><button class="btn secondary" id="r-cancel">Cancel</button><button class="btn primary" id="r-save">Restock</button></div>';
  const modal = openModal(wrap);
  $('#r-cancel', wrap).onclick = () => modal.close();
  $('#r-save', wrap).onclick = async () => {
    const qty = Number($('#r-qty', wrap).value);
    if (!Number.isInteger(qty) || qty < 1) { $('#r-err', wrap).textContent = 'Enter a whole number of 1 or more.'; return; }
    const save = $('#r-save', wrap);
    const errorBox = $('#r-err', wrap);
    if (save.disabled) return;
    save.disabled = true;
    errorBox.textContent = '';
    try {
      await DAO.ProductDAO.restock(p.id, qty, $('#r-exp', wrap).value || null);
    } catch (error) {
      errorBox.textContent = error.message;
      return;
    } finally {
      save.disabled = false;
    }
    modal.close();
    toast(p.name + ' restocked (+' + qty + ').', 'success');
    render();
  };
}

// =================== TAB 4: ORDERS ===================
function renderOrders() {
  $('#content').innerHTML =
    '<div class="section-title">All orders</div>' +
    '<div class="table-wrap"><table><thead><tr><th>Order ID</th><th>Placed at</th><th>Customer</th><th>Address</th><th>Items</th><th class="num">Total</th><th>Status</th><th>Deliveryman</th></tr></thead><tbody>' +
    (orders.map(o =>
      '<tr><td><b>' + esc(orderCode(o.id)) + '</b></td><td>' + esc(o.dateTime || o.date) + '</td><td>' + esc(o.customerName) + '</td>' +
      '<td>' + esc(o.address) + '</td><td>' + o.items.map(i => esc(i.name) + ' ×' + i.qty).join(', ') + '</td>' +
      '<td class="num">' + money(o.total) + '</td><td>' + statusBadge(o.status) + '</td>' +
      '<td><div>' + esc(o.deliverymanName || 'Unassigned') + '</div>' +
      (o.status === 'PENDING' ? '<button type="button" class="btn secondary small" data-assign-order="' + o.id + '">' +
        (o.deliverymanId ? 'Reassign' : 'Assign') + '</button>' : '') + '</td></tr>').join('')
      || '<tr><td colspan="8" class="empty">No orders yet.</td></tr>') +
    '</tbody></table></div>';

  $$('[data-assign-order]').forEach(button => button.onclick = () => {
    const order = orders.find(item => item.id === Number(button.dataset.assignOrder));
    if (order) assignOrderForm(order);
  });
}

function orderContactOptions(contacts, identifier = contact => contact.username) {
  return contacts.map(contact =>
    '<option value="' + contact.id + '">' + esc(contact.name + ' (' + identifier(contact) + ')') + '</option>'
  ).join('');
}

async function assignOrderForm(order) {
  let deliverymen;
  try {
    ({ deliverymen } = await DAO.OrderDAO.findOrderOptions());
  } catch (error) {
    toast(error.message, 'error');
    return;
  }
  if (tab !== 'orders') return;
  const choices = deliverymen.filter(contact => contact.id !== order.deliverymanId);
  if (!choices.length) {
    toast('No other active deliveryman is available.', 'error');
    return;
  }

  const form = document.createElement('form');
  form.innerHTML = '<h3>Assign ' + esc(orderCode(order.id)) + '</h3>' +
    '<div class="field"><label for="order-deliveryman">Deliveryman</label>' +
    '<select id="order-deliveryman" required><option value="">Select a deliveryman</option>' +
    orderContactOptions(choices, contact => contact.staffId?.trim() || 'No staff ID') + '</select></div>' +
    '<div class="error-text" data-order-error role="alert"></div>' +
    '<div class="modal-actions"><button type="button" class="btn secondary" data-order-cancel>Cancel</button>' +
    '<button type="submit" class="btn primary">Assign</button></div>';
  submitManagerOrderForm(form, async () => {
    const deliverymanId = Number($('#order-deliveryman', form).value);
    await DAO.OrderDAO.assignDeliveryman(order.id, deliverymanId, order.deliverymanId ?? null);
    return 'Deliveryman assigned.';
  });
}

function submitManagerOrderForm(form, save) {
  const modal = openModal(form);
  $('[data-order-cancel]', form).onclick = () => modal.close();
  form.onsubmit = async event => {
    event.preventDefault();
    const button = $('button[type="submit"]', form);
    if (button.disabled) return;
    button.disabled = true;
    const errorBox = $('[data-order-error]', form);
    errorBox.textContent = '';
    try {
      const message = await save();
      modal.close();
      toast(message, 'success');
      render();
    } catch (error) {
      errorBox.textContent = error.message;
      if (error.status === 409 && tab === 'orders') render();
    } finally {
      button.disabled = false;
    }
  };
}

// =================== TAB 5: SALES REPORT (+ print / save as PDF) ===================
function renderReport() {
  // 1. which orders are in the chosen period
  const invalidPeriod = reportFrom && reportTo && reportFrom > reportTo;
  const list = invalidPeriod ? [] : orders.filter(o => (!reportFrom || o.date >= reportFrom) && (!reportTo || o.date <= reportTo));
  const delivered = list.filter(o => o.status === 'DELIVERED');
  const revenue = Math.round(delivered.reduce((s, o) => s + o.total, 0) * 100) / 100;
  const average = delivered.length ? revenue / delivered.length : 0;

  // 2. orders by status
  const counts = { PENDING: 0, BEING_DELIVERED: 0, DELIVERED: 0 };
  list.forEach(o => { counts[o.status] += 1; });
  const maxCount = Math.max(1, ...Object.values(counts));
  const colors = { PENDING: '#90a4ae', BEING_DELIVERED: '#ff9800', DELIVERED: '#1b9a3b' };

  // 3. best-selling products and sales per category (every order in the period)
  const categoryOf = new Map(products.map(product => [product.id, product.category]));
  const units = new Map();
  const byCategory = new Map();
  list.forEach(order => order.items.forEach(item => {
    const product = units.get(item.productId) || { id: item.productId, name: item.name, qty: 0 };
    product.qty += item.qty;
    units.set(item.productId, product);
    const category = categoryOf.get(item.productId) || 'Other';
    const lineCents = item.qty * Math.round(item.unitPrice * 100);
    byCategory.set(category, (byCategory.get(category) || 0) + lineCents);
  }));
  const top = [...units.values()].sort((a, b) => b.qty - a.qty || a.id - b.id).slice(0, 5);
  const topMax = Math.max(1, top[0]?.qty ?? 0);
  const cats = [...byCategory].sort((a, b) => b[1] - a[1]);
  const catMax = Math.max(1, cats[0]?.[1] ?? 0);

  const period = (!reportFrom && !reportTo) ? 'All dates'
    : (reportFrom || 'the beginning') + '  to  ' + (reportTo || 'today');
  const bar = (label, text, pct, color) =>
    '<div class="bar-row"><div class="bar-label">' + esc(label) + '</div><div class="bar-track"><div class="bar-fill" style="width:' +
    pct + '%;background:' + color + '"></div></div><div class="bar-count wide">' + esc(text) + '</div></div>';

  $('#content').innerHTML =
    // ----- on screen only: title, date filter and the print button -----
    '<div class="no-print">' +
      '<div class="section-title">Sales report</div>' +
      '<div class="card"><div class="form-row" style="margin-top:0">' +
        '<div class="field"><label>From</label><input id="rp-from" type="date" value="' + esc(reportFrom) + '"></div>' +
        '<div class="field"><label>To</label><input id="rp-to" type="date" value="' + esc(reportTo) + '"></div>' +
        '<button class="btn secondary" id="rp-clear">Clear dates</button>' +
        '<button class="btn primary" id="rp-print"' + (invalidPeriod ? ' disabled' : '') + '>' +
        icon('printer') + 'Print / Save as PDF</button>' +
      '</div>' + (invalidPeriod ? '<p class="error-text" role="alert">The end date must be on or after the start date.</p>' : '') +
      '</div>' +
    '</div>' +

    // ----- the report itself (this part is what gets printed) -----
    '<div id="report-sheet">' +
      '<div class="print-only report-head">' +
        '<div class="report-title">' + icon('cart') + 'Grocery Store — Sales report</div>' +
        '<div>Period: ' + esc(period) + '</div>' +
        '<div>Generated: ' + esc(new Date().toLocaleString()) + ' by ' + esc(me.name) + '</div>' +
      '</div>' +
      '<div class="stats" style="margin-top:16px">' +
        '<div class="stat"><div class="muted">Total orders</div><div class="stat-value">' + list.length + '</div></div>' +
        '<div class="stat"><div class="muted">Delivered orders</div><div class="stat-value">' + delivered.length + '</div></div>' +
        '<div class="stat"><div class="muted">Revenue (delivered)</div><div class="stat-value">' + money(revenue) + '</div></div>' +
        '<div class="stat"><div class="muted">Average delivered order</div><div class="stat-value">' + money(average) + '</div></div>' +
      '</div>' +
      '<div class="card"><div class="section-title">Orders by status</div>' +
        Object.entries(counts).map(([k, v]) => bar(statusLabel(k), String(v), v / maxCount * 100, colors[k])).join('') +
      '</div>' +
      '<div class="card" style="margin-top:16px"><div class="section-title">Best-selling products (units ordered)</div>' +
        (top.length ? top.map(product => bar(product.name + ' (#' + product.id + ')', String(product.qty), product.qty / topMax * 100, 'var(--brand)')).join('')
                    : '<div class="muted">No sales in this period.</div>') +
      '</div>' +
      '<div class="card" style="margin-top:16px"><div class="section-title">Sales by category (value ordered)</div>' +
        (cats.length ? cats.map(([k, v]) => bar(k, money(v / 100), v / catMax * 100, 'var(--brand-dark)')).join('')
                     : '<div class="muted">No sales in this period.</div>') +
      '</div>' +
      '<div class="section-title" style="margin-top:20px">Orders in this period</div>' +
      '<div class="table-wrap"><table><thead><tr><th>Order ID</th><th>Placed at</th><th>Customer</th><th class="num">Total</th><th>Status</th></tr></thead><tbody>' +
        (list.map(o => '<tr><td><b>' + esc(orderCode(o.id)) + '</b></td><td>' + esc(o.dateTime || o.date) + '</td><td>' + esc(o.customerName) +
          '</td><td class="num">' + money(o.total) + '</td><td>' + esc(statusLabel(o.status)) + '</td></tr>').join('')
          || '<tr><td colspan="5" class="empty">No orders in this period.</td></tr>') +
      '</tbody></table></div>' +
      '<p class="legend">Revenue counts delivered orders only. The product and category charts count every order in the period, grouped by the current product category.</p>' +
    '</div>';

  $('#rp-from').onchange = e => { reportFrom = e.target.value; renderReport(); };
  $('#rp-to').onchange = e => { reportTo = e.target.value; renderReport(); };
  $('#rp-clear').onclick = () => { reportFrom = ''; reportTo = ''; renderReport(); };
  // in the print window choose "Save as PDF" as the printer to get a PDF file
  $('#rp-print').onclick = () => window.print();
}

init();
