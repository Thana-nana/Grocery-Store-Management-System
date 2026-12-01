'use strict';

const me = requireRole('DELIVERYMAN');
let orders = [];
let selectedId = null;
let loaded = false;
let currentReload = null;
let changingStatus = false;

function init() {
  if (!me) return;
  $('#who').innerHTML = icon('user') + esc(me.name);
  $('#logout').onclick = logout;
  $('.two-col .section-title').insertAdjacentHTML('afterend',
    '<button type="button" class="btn secondary small" id="delivery-refresh">Refresh</button>' +
    '<p class="muted" id="delivery-summary" role="status">Loading assigned orders…</p>' +
    '<p class="error-text" id="delivery-error" role="alert" hidden></p>');
  $('#delivery-refresh').onclick = reload;
  $('#rows').onclick = event => {
    const row = event.target.closest('tr[data-id]');
    if (!row) return;
    selectedId = Number(row.dataset.id);
    renderOrders();
    $('#delivery-detail-heading')?.focus();
  };

  reload();
  setInterval(() => {
    if (!document.hidden && !changingStatus) reload();
  }, 5000);
}

function redirectIfSignedOut(error) {
  if (error.status !== 401) return false;
  sessionStorage.removeItem('groceryAccount');
  location.replace('/');
  return true;
}

function reload() {
  if (!currentReload) currentReload = loadOrders().finally(() => { currentReload = null; });
  return currentReload;
}

async function loadOrders() {
  const refresh = $('#delivery-refresh');
  const errorBox = $('#delivery-error');
  refresh.disabled = true;
  try {
    const latest = await DAO.OrderDAO.findForDeliveryman();
    const changed = !loaded || JSON.stringify(latest) !== JSON.stringify(orders);
    orders = latest;
    loaded = true;
    errorBox.hidden = true;
    if (changed) renderOrders();
  } catch (error) {
    if (redirectIfSignedOut(error)) return;
    errorBox.textContent = loaded ? 'Could not refresh orders. ' + error.message : error.message;
    errorBox.hidden = false;
    if (!loaded) {
      $('#delivery-summary').textContent = '';
      $('#rows').innerHTML = '<tr><td colspan="4" class="empty">Orders could not be loaded. Try Refresh.</td></tr>';
    }
  } finally {
    refresh.disabled = changingStatus;
  }
}

function renderOrders() {
  if (!loaded) return;
  const visible = orders;
  const selected = visible.find(order => order.id === selectedId) ?? visible[0];
  selectedId = selected?.id ?? null;

  const summary = visible.length + (visible.length === 1 ? ' assigned order' : ' assigned orders');
  if ($('#delivery-summary').textContent !== summary) $('#delivery-summary').textContent = summary;

  $('#rows').innerHTML = visible.length ? visible.map(order => {
    const state = { DELIVERED: 'row-done', BEING_DELIVERED: 'row-active' }[order.status] || '';
    const active = order.id === selectedId;
    return '<tr class="clickable ' + state + (active ? ' selected' : '') + '" data-id="' + order.id + '">' +
      '<td><button type="button" class="btn secondary small" aria-pressed="' + active + '">' +
      esc(orderCode(order.id)) + '</button></td><td>' + esc(order.customerName) + '</td>' +
      '<td>' + esc(order.address) + '</td><td>' + statusBadge(order.status) + '</td></tr>';
  }).join('') : '<tr><td colspan="4" class="empty">' +
    'No orders assigned yet.</td></tr>';

  renderDetails(selected);
}

function renderDetails(order) {
  const box = $('#details');
  if (!order) {
    box.innerHTML = '<h2 class="section-title">Order details</h2><p class="muted">Details will appear when an order is assigned to you.</p>';
    return;
  }

  const next = { PENDING: 'BEING_DELIVERED', BEING_DELIVERED: 'DELIVERED' }[order.status];
  const label = next === 'BEING_DELIVERED' ? 'Start delivery' : 'Mark as Delivered';
  const items = order.items.map(item => '<li><span>' + esc(item.name) + '</span><b>×' + item.qty + '</b></li>').join('');
  box.innerHTML =
    '<h2 class="section-title" id="delivery-detail-heading" tabindex="-1">Order ' + esc(orderCode(order.id)) + '</h2>' +
    '<ul class="detail-list">' +
      '<li><b>Status:</b> ' + statusBadge(order.status) + '</li>' +
      '<li><b>Placed at:</b> ' + esc(order.dateTime || order.date || '—') + '</li>' +
      '<li><b>Customer:</b> ' + esc(order.customerName) + '</li>' +
      '<li><b>Delivery address:</b> ' + esc(order.address) + '</li>' +
    '</ul>' +
    '<h3 class="delivery-items-title">Items</h3><ul class="delivery-items">' + items + '</ul>' +
    '<p class="delivery-total"><b>Total</b><strong>' + money(order.total) + '</strong></p>' +
    (next ? '<button type="button" class="btn primary block" id="advance">' + label + '</button>'
      : '<p class="success-text">' + icon('check') + 'This order has been delivered.</p>');

  const action = $('#advance');
  if (action) action.onclick = () => advanceOrder(order, next, label, action);
}

async function advanceOrder(order, next, label, action) {
  if (changingStatus) return;
  changingStatus = true;
  action.disabled = true;
  const refresh = $('#delivery-refresh');
  try {
    if (!await confirmDialog(label + ' for order ' + orderCode(order.id) + '?', 'Please confirm', label)) return;
    await currentReload;
    await DAO.OrderDAO.updateStatus(order.id, next);
    toast(orderCode(order.id) + ' is now ' + statusLabel(next) + '.', 'success');
    await reload();
  } catch (error) {
    if (!redirectIfSignedOut(error)) {
      toast(error.message, 'error');
      await reload();
    }
  } finally {
    changingStatus = false;
    action.disabled = false;
    refresh.disabled = Boolean(currentReload);
  }
}

init();
