import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { dateTime, money, terminal } from './api';
import { LoadState, useLoad, useStore } from './context';

export function Login({ register = false }) {
  const { api, setSession } = useStore();
  const navigate = useNavigate();
  const { state } = useLocation();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function submit(event) {
    event.preventDefault();
    setBusy(true);
    setError('');
    const body = Object.fromEntries(new FormData(event.currentTarget));
    try {
      const session = await api('/auth/' + (register ? 'register' : 'login'), { method: 'POST', body });
      setSession(session);
      navigate(state?.from || (session.role === 'ADMIN' ? '/admin' : '/'), { replace: true });
    } catch (error) {
      setError(error.message);
    } finally {
      setBusy(false);
    }
  }

  return <section className="panel narrow">
    <h1>{register ? 'Create an account' : 'Sign in'}</h1>
    <form className="stack" onSubmit={submit}>
      {register && <label>Full name<input name="name" autoComplete="name" maxLength={100} required /></label>}
      <label>Email<input name="email" type="email" autoComplete="email" maxLength={254} required /></label>
      <label>Password<input name="password" type="password" autoComplete={register ? 'new-password' : 'current-password'} minLength={register ? 8 : undefined} maxLength={72} required /></label>
      {error && <p className="error" role="alert">{error}</p>}
      <button disabled={busy}>{busy ? 'Please wait…' : register ? 'Create account' : 'Sign in'}</button>
    </form>
    <p><Link className="text-link" state={state} to={register ? '/login' : '/register'}>{register ? 'Already registered? Sign in' : 'New to OrderFlow? Create an account'}</Link></p>
  </section>;
}

function Summary({ cart }) {
  return <aside className="panel summary">
    <h2>Order summary</h2>
    <p>{cart.items.reduce((count, item) => count + item.qty, 0)} units</p>
    <div className="summary-row"><span>Shipping</span><span>{money.format(0)}</span></div>
    <div className="summary-row total"><strong>Total</strong><strong>{money.format(cart.total)}</strong></div>
  </aside>;
}

function CartItem({ item, busy, change }) {
  const [quantity, setQuantity] = useState(item.qty);
  useEffect(() => setQuantity(item.qty), [item.qty]);
  return <li className="line">
    <div><strong>{item.name}</strong><p>{money.format(item.unitPrice)} each{!item.active && ' · Inactive'}</p></div>
    <form className="actions" onSubmit={event => { event.preventDefault(); change(item.productId, Number(quantity)); }}>
      <label>Qty<input type="number" min="1" max="99" value={quantity} onChange={event => setQuantity(event.target.value)} required /></label>
      <button className="secondary" disabled={busy || !item.active}>Update</button>
      <button className="secondary" type="button" disabled={busy} onClick={() => change(item.productId, 0)}>Remove</button>
    </form>
  </li>;
}

export function CartPage() {
  const { cart, cartError, refreshCart, putItem } = useStore();
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function change(id, qty) {
    setBusy(true);
    setError('');
    try { await putItem(id, qty); }
    catch (error) { setError(error.message); }
    finally { setBusy(false); }
  }

  return <>
    <h1>Your cart</h1>
    <LoadState loading={!cart && !cartError} error={cartError} reload={refreshCart} />
    {error && <p className="error panel" role="alert">{error}</p>}
    {cart && (!cart.items.length ? <p className="panel">Your cart is empty. <Link className="text-link" to="/">Browse products</Link></p> :
      <div className="split"><section className="panel">
        <ul className="lines">{cart.items.map(item => <CartItem key={item.productId} item={item} busy={busy} change={change} />)}</ul>
        {cart.items.every(item => item.active) ? <Link className="button" to="/checkout">Continue to checkout</Link> :
          <p className="error">Remove inactive products to continue.</p>}
      </section><Summary cart={cart} /></div>)}
  </>;
}

export function Checkout() {
  const { api, cart, cartError, refreshCart, session } = useStore();
  const navigate = useNavigate();
  const request = useRef(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function submit(event) {
    event.preventDefault();
    if (busy) return;
    const { paymentMode, ...address } = Object.fromEntries(new FormData(event.currentTarget));
    const body = { address, paymentMode };
    const signature = JSON.stringify(body);
    if (request.current?.signature !== signature) request.current = { signature, key: crypto.randomUUID() };
    setBusy(true);
    setError('');
    try {
      const order = await api('/orders', { method: 'POST', body, headers: { 'Idempotency-Key': request.current.key } });
      navigate('/orders/' + order.orderId, { replace: true });
    } catch (error) {
      setError(error.message);
    } finally {
      setBusy(false);
    }
  }

  return <>
    <Link className="text-link" to="/cart">← Back to cart</Link>
    <h1>Checkout</h1>
    <LoadState loading={!cart && !cartError} error={cartError} reload={refreshCart} />
    {cart && (cart.items.length ? <div className="split">
      <form className="panel stack" onSubmit={submit}>
        <h2>Delivery address</h2>
        <label>Full name<input name="name" defaultValue={session.name} autoComplete="name" maxLength={100} required /></label>
        <label>Street address<input name="street" autoComplete="street-address" maxLength={180} required /></label>
        <div className="form-grid">
          <label>City<input name="city" autoComplete="address-level2" maxLength={80} required /></label>
          <label>PIN code<input name="pin" inputMode="numeric" autoComplete="postal-code" pattern="[1-9][0-9]{5}" title="Six-digit Indian PIN code" required /></label>
        </div>
        <label>Demo payment<select name="paymentMode"><option value="DEMO">Simulate payment success</option><option value="DECLINE">Simulate payment decline</option></select></label>
        {error && <p className="error" role="alert">{error}</p>}
        <button disabled={busy || cart.items.some(item => !item.active)}>{busy ? 'Submitting…' : 'Place order'}</button>
      </form><Summary cart={cart} />
    </div> : <p className="panel">Your cart is empty. <Link className="text-link" to="/">Browse products</Link></p>)}
  </>;
}

export function Badge({ status }) {
  return <span className={'badge ' + status.toLowerCase()}>{status.replaceAll('_', ' ')}</span>;
}

const orderName = id => 'OF-' + id.slice(0, 8).toUpperCase();

export function OrderList() {
  const { api } = useStore();
  const result = useLoad(useCallback(signal => api('/orders', { signal }), [api]));
  return <>
    <h1>My orders</h1>
    <LoadState {...result} />
    {result.data && <section className="panel">
      {result.data.length ? <ul className="lines">{result.data.map(order => <li key={order.orderId} className="line">
        <div><Link className="text-link" to={'/orders/' + order.orderId}>{orderName(order.orderId)}</Link><p>{dateTime.format(new Date(order.createdAt))}</p></div>
        <Badge status={order.status} /><strong>{money.format(order.total)}</strong>
      </li>)}</ul> : <p>You haven’t placed any orders yet.</p>}
    </section>}
  </>;
}

export function OrderDetail() {
  const { id } = useParams();
  const { api, refreshCart } = useStore();
  const [view, setView] = useState({ order: null, error: '' });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    let timer;
    async function load() {
      try {
        const order = await api('/orders/' + id, { signal: controller.signal });
        if (controller.signal.aborted) return;
        setView({ order, error: '' });
        if (terminal(order.status)) refreshCart();
        else timer = setTimeout(load, 1500);
      } catch (error) {
        if (!controller.signal.aborted) setView(previous => ({ ...previous, error: error.message }));
      }
    }
    load();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [api, id, attempt, refreshCart]);

  const { order, error } = view;
  return <>
    <Link className="text-link" to="/orders">← My orders</Link>
    <LoadState loading={!order && !error} error={error} reload={() => setAttempt(value => value + 1)} />
    {order && <>
      <div className="section-title"><h1>Order {orderName(order.orderId)}</h1><Badge status={order.status} /></div>
      {!terminal(order.status) && <p role="status">Your order is being processed. This page updates automatically.</p>}
      {order.failureReason && <p className="panel error" role="status">{order.failureReason} <Link to="/cart">Return to cart</Link></p>}
      <div className="split">
        <section className="panel"><h2>Order items</h2>
          <ul className="lines">{order.items.map(item => <li className="line" key={item.productId}>
            <span>{item.name} × {item.qty}</span><strong>{money.format(item.qty * item.unitPrice)}</strong>
          </li>)}</ul>
          <p className="price">Total {money.format(order.total)}</p>
          {order.status === 'CONFIRMED' && <button className="secondary" onClick={() => window.print()}>Print receipt</button>}
        </section>
        <aside className="panel"><h2>Delivery address</h2><p>{order.address.name}<br />{order.address.street}<br />{order.address.city} {order.address.pin}</p>
          <p>{dateTime.format(new Date(order.createdAt))}</p>
        </aside>
      </div>
    </>}
  </>;
}
