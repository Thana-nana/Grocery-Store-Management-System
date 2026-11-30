// Browser API for the Java server.
(function (global) {
  'use strict';

  const KEY = 'grocerystore_db_v2';
  const STATUS = { PENDING: 'PENDING', BEING_DELIVERED: 'BEING_DELIVERED', DELIVERED: 'DELIVERED' };

  // Java: InsufficientStockException
  class InsufficientStockError extends Error {
    constructor(productName, available) {
      super('Not enough stock for ' + productName + '. Available: ' + available);
      this.name = 'InsufficientStockError';
      this.available = available;
    }
  }

  // UserDAO      returns { id, name, username, phone, role, address, staffId }
  // =====================================================================
  async function accountRequest(path, data) {
    const response = await fetch(path, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(data)
    });
    if (response.status === 401) return null;
    if (!response.headers.get('Content-Type')?.includes('application/json')) {
      throw new Error('Open the website through the Java server.');
    }
    const result = await response.json();
    if (!response.ok) throw new Error(result.message);
    return result;
  }

  const UserDAO = {
    async currentSession() {
      const response = await fetch('/api/session', { cache: 'no-store' });
      if (response.status === 401) return null;
      if (!response.ok) throw new Error('Could not check the login session.');
      return response.json();
    },
    authenticate(username, password) {
      return accountRequest('/api/login', { username, password });
    },
    insert(customer) {
      return accountRequest('/api/register', customer);
    }
  };

  // =====================================================================
  // ProductDAO   returns { id, name, price, expirationDate, categoryId, category,
  //                        quantity, lowStockThreshold, restockDate }
  // =====================================================================
  async function managerProductRequest(path, options) {
    const response = await fetch(path, options);
    const data = response.headers.get('Content-Type')?.includes('application/json')
      ? await response.json() : null;
    if (!response.ok || data == null) {
      const error = new Error(data?.message || 'The product API did not respond correctly.');
      error.status = response.status;
      throw error;
    }
    return data;
  }

  const ProductDAO = {
    findManagerCatalog() {
      return managerProductRequest('/api/manager/products', { signal: AbortSignal.timeout(20000) });
    },
    discardBatch(id, batchId) {
      return managerProductRequest('/api/manager/batches', {
        method: 'DELETE',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ id, batchId })
      });
    },
        async findCatalog() {
      const response = await fetch('/api/products');

      if (!response.ok) {
        throw new Error('Could not load products.');
      }

      return response.json();
    },
    findAll() { return ProductDAO.findCatalog(); },
    async search(keyword) {
      const term = String(keyword || '').toLowerCase().trim();
      const products = await ProductDAO.findCatalog();
      return products.filter(product => product.name.toLowerCase().includes(term));
    },
    // p = { name, price, categoryId, expirationDate|null, quantity, lowStockThreshold }
    // Creates the product and its initial lot when quantity is positive.
    insert(product) {
      return managerProductRequest('/api/manager/products', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(product)
      });
    },
    update({ id, ...product }) {
      return managerProductRequest('/api/manager/products', {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ id, product })
      });
    },
    // Archive the product from active catalog views while preserving order history.
    delete(id) {
      return managerProductRequest('/api/manager/products', {
        method: 'DELETE',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ id })
      });
    },
    // Manager.restock(): add units and record today as the restock date
    restock(id, quantity, expirationDate) {
      return managerProductRequest('/api/manager/products', {
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ id, quantity, expirationDate })
      });
    },

    // ----- categories: { id, name, description } -----
    findCategories() {
      return managerProductRequest('/api/manager/categories', { signal: AbortSignal.timeout(20000) });
    },
    insertCategory(category) {
      return managerProductRequest('/api/manager/categories', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(category)
      });
    },
    deleteCategory(id, replacement = {}) {
      return managerProductRequest('/api/manager/categories', {
        method: 'DELETE',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ id, ...replacement })
      });
    }
  };

  // =====================================================================
  // OrderDAO     returns { id, customerId, customerName, date, dateTime, status, total,
  //                        address, deliverymanId, deliverymanName,
  //                        items: [{ productId, name, qty, unitPrice }] }
  // =====================================================================
  async function orderRequest(options, path = '/api/orders') {
    let response;
    try {
      response = await fetch(path, options);
    } catch {
      throw new Error('Could not reach the order server. Check My Orders before retrying.');
    }
    if (response.status === 401) {
      const error = new Error('Your login session has expired. Log in again to continue.');
      error.status = 401;
      throw error;
    }
    if (!response.headers.get('Content-Type')?.includes('application/json')) {
      throw new Error('The order server did not return a response. Check My Orders before retrying.');
    }
    const result = await response.json();
    if (!response.ok) {
      const error = new Error(result.message || 'Could not complete the order request.');
      error.status = response.status;
      throw error;
    }
    return result;
  }

  const OrderDAO = {
    createOrder(order) {
      return orderRequest({
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ items: order.items })
      });
    },

    findAll() {
      return orderRequest({ signal: AbortSignal.timeout(20000) }, '/api/manager/orders');
    },
    findByCustomer() {
      return orderRequest();
    },
    findOrderOptions() {
      return orderRequest(undefined, '/api/manager/order-options');
    },
    assignDeliveryman(orderId, deliverymanId, previousDeliverymanId) {
      return orderRequest({
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ orderId, deliverymanId, previousDeliverymanId })
      }, '/api/manager/orders');
    },
    findForDeliveryman() {
      return orderRequest(undefined, '/api/deliveryman/orders');
    },
    updateStatus(orderId, status) {
      return orderRequest({
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ orderId, status })
      }, '/api/deliveryman/orders');
    }
  };

  function reset() { try { localStorage.removeItem(KEY); } catch (e) { /* ignore */ } }

  global.DAO = { UserDAO, ProductDAO, OrderDAO, STATUS, InsufficientStockError, reset };
})(window);
