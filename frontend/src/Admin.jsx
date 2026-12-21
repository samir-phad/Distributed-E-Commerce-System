import { useCallback, useState } from 'react';
import { Link } from 'react-router-dom';
import { dateTime, money } from './api';
import { Badge } from './Customer';
import { LoadState, useLoad, useStore } from './context';

const blank = { sku: '', name: '', category: '', description: '', price: '', active: true };
const statuses = ['PENDING', 'RESERVED', 'PAYMENT_PENDING', 'CANCEL_PENDING', 'CONFIRMED', 'CANCELLED'];

function ProductEditor({ product, cancel, save, busy }) {
  const [form, setForm] = useState(product || blank);
  function field(key) {
    return { value: form[key], onChange: event => setForm({ ...form, [key]: event.target.value }) };
  }
  return <form className="panel stack" onSubmit={event => { event.preventDefault(); save(form); }}>
    <h2>{product ? 'Edit product' : 'New product'}</h2>
    <div className="form-grid">
      <label>SKU<input {...field('sku')} maxLength={40} required /></label>
      <label>Name<input {...field('name')} maxLength={100} required /></label>
      <label>Category<input {...field('category')} maxLength={60} required /></label>
      <label>Price (INR)<input {...field('price')} type="number" min=".01" max="9999999999.99" step=".01" required /></label>
    </div>
    <label>Description<textarea {...field('description')} maxLength={500} required /></label>
    <label className="check"><input type="checkbox" checked={form.active} onChange={event => setForm({ ...form, active: event.target.checked })} /> Show in storefront</label>
    <div className="actions"><button disabled={busy}>Save product</button><button className="secondary" type="button" onClick={cancel}>Cancel</button></div>
  </form>;
}

export function Admin() {
  const { api } = useStore();
  const [tab, setTab] = useState('Overview');
  const [editing, setEditing] = useState(null);
  const [adjusting, setAdjusting] = useState(null);
  const [status, setStatus] = useState('');
  const [notice, setNotice] = useState(null);
  const [busy, setBusy] = useState(false);
  const [payment, setPayment] = useState(null);
  const state = useLoad(useCallback(async signal => {
    const [products, stock, orders] = await Promise.all([
      api('/admin/products', { signal }), api('/products/stock', { signal }), api('/admin/orders', { signal })
    ]);
    return { products, stock: new Map(stock.map(item => [item.productId, item])), orders };
  }, [api]));

  function switchTab(next) {
    setTab(next);
    setNotice(null);
    setPayment(null);
    setEditing(null);
    setAdjusting(null);
  }

  async function mutate(operation, message, done) {
    setBusy(true);
    setNotice(null);
    try {
      const data = await operation();
      if (message) setNotice({ text: message });
      done(data);
    } catch (error) {
      setNotice({ text: error.message, error: true });
    } finally {
      setBusy(false);
    }
  }

  function saveProduct(form) {
    const path = form.id ? '/admin/products/' + form.id : '/admin/products';
    const { sku, name, category, description, price, active } = form;
    mutate(() => api(path, { method: form.id ? 'PATCH' : 'POST', body: { sku, name, category, description, price, active } }),
      'Product saved.', () => { setEditing(null); state.reload(); });
  }

  function adjustStock(event) {
    event.preventDefault();
    const { delta, reason } = Object.fromEntries(new FormData(event.currentTarget));
    mutate(() => api('/admin/stock/' + adjusting.id + '/adjust', { method: 'POST', body: { delta: Number(delta), reason } }),
      'Stock adjusted.', () => { setAdjusting(null); state.reload(); });
  }

  function inspectPayment(order) {
    setPayment(null);
    mutate(() => api('/admin/orders/' + order.orderId + '/payment'), null, setPayment);
  }

  const { data } = state;
  return <>
    <div className="section-title"><h1>Admin console</h1><button className="secondary" onClick={state.reload}>Refresh</button></div>
    <nav className="tabs" aria-label="Admin sections">
      {['Overview', 'Products', 'Inventory', 'Orders'].map(value => <button type="button" className={tab === value ? '' : 'secondary'} aria-pressed={tab === value} key={value} onClick={() => switchTab(value)}>{value}</button>)}
    </nav>
    {notice && <p className={'panel ' + (notice.error ? 'error' : '')} role={notice.error ? 'alert' : 'status'}>{notice.text}</p>}
    <LoadState {...state} />
    {data && <>
      {tab === 'Overview' && <div className="product-grid">
        <article className="panel metric"><h2>Orders</h2><strong>{data.orders.length}</strong><p>Recent orders</p><button onClick={() => switchTab('Orders')}>View orders</button></article>
        <article className="panel metric"><h2>Inventory</h2><strong>{data.products.filter(product => product.active && (data.stock.get(product.id)?.available ?? 0) <= 3).length}</strong><p>Active products low on stock</p><button onClick={() => switchTab('Inventory')}>Manage stock</button></article>
        <article className="panel metric"><h2>Payments</h2><strong>{data.orders.filter(order => order.status === 'CONFIRMED').length}</strong><p>Confirmed recent orders</p><button onClick={() => switchTab('Orders')}>Inspect payments</button></article>
      </div>}
      {tab === 'Products' && <>
        <div className="section-title"><h2>Products</h2><button onClick={() => setEditing({})}>New product</button></div>
        {editing && <ProductEditor key={editing.id || 'new'} product={editing.id ? editing : null} cancel={() => setEditing(null)} save={saveProduct} busy={busy} />}
        <div className="panel table-wrap"><table><thead><tr><th>Product</th><th>SKU</th><th>Price</th><th>Visibility</th><th>Action</th></tr></thead>
          <tbody>{data.products.map(product => <tr key={product.id}><td>{product.name}</td><td>{product.sku}</td><td>{money.format(product.price)}</td><td>{product.active ? 'Active' : 'Inactive'}</td><td><button className="secondary" onClick={() => setEditing(product)}>Edit</button></td></tr>)}</tbody>
        </table></div>
      </>}
      {tab === 'Inventory' && <>
        <h2>Stock levels</h2>
        {adjusting && <form className="panel stack" key={adjusting.id} onSubmit={adjustStock}>
          <h3>Adjust stock for {adjusting.name}</h3>
          <label>Units to add or remove<input name="delta" type="number" step="1" min="-100000" max="100000" required placeholder="Example: 10 or -2" /></label>
          <label>Audit reason<input name="reason" maxLength={255} required /></label>
          <div className="actions"><button disabled={busy}>Apply adjustment</button><button className="secondary" type="button" onClick={() => setAdjusting(null)}>Cancel</button></div>
        </form>}
        <div className="panel table-wrap"><table><thead><tr><th>Product</th><th>Available</th><th>Reserved</th><th>Action</th></tr></thead>
          <tbody>{data.products.map(product => <tr key={product.id}><td>{product.name}</td><td>{data.stock.get(product.id)?.available ?? 0}</td><td>{data.stock.get(product.id)?.reserved ?? 0}</td><td><button className="secondary" onClick={() => setAdjusting(product)}>Adjust</button></td></tr>)}</tbody>
        </table></div>
      </>}
      {tab === 'Orders' && <>
        <div className="section-title"><h2>Recent orders</h2><label>Order status<select value={status} onChange={event => setStatus(event.target.value)}><option value="">All statuses</option>{statuses.map(value => <option key={value} value={value}>{value.replaceAll('_', ' ')}</option>)}</select></label></div>
        {payment && <article className="panel"><h3>Payment details</h3><p><Badge status={payment.status} /> {money.format(payment.amount)}</p><p className="muted">Reference {payment.providerRef}</p></article>}
        <div className="panel table-wrap"><table><thead><tr><th>Order</th><th>Placed</th><th>Status</th><th>Total</th><th>Payment</th></tr></thead>
          <tbody>{data.orders.filter(order => !status || order.status === status).map(order => <tr key={order.orderId}>
            <td><Link className="text-link" to={'/orders/' + order.orderId}>OF-{order.orderId.slice(0, 8).toUpperCase()}</Link></td>
            <td>{dateTime.format(new Date(order.createdAt))}</td><td><Badge status={order.status} /></td>
            <td>{money.format(order.total)}</td><td><button className="secondary" disabled={busy} onClick={() => inspectPayment(order)}>Inspect</button></td>
          </tr>)}</tbody>
        </table>{!data.orders.some(order => !status || order.status === status) && <p>No orders match this filter.</p>}</div>
      </>}
    </>}
  </>;
}
