import { useCallback, useEffect, useMemo, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter, Link, NavLink, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { createApi } from './api';
import { Store, useStore } from './context';
import { Shop, Product } from './Shop';
import { CartPage, Checkout, Login, OrderDetail, OrderList } from './Customer';
import { Admin } from './Admin';
import './style.css';

function Protected({ admin, children }) {
  const { session } = useStore();
  const location = useLocation();
  if (!session) return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  if (admin && session.role !== 'ADMIN') return <Navigate to="/" replace />;
  return children;
}

function App() {
  const [session, setSession] = useState(null);
  const [cartState, setCartState] = useState(null);
  const token = session?.token;
  const cart = cartState?.token === token ? cartState?.cart : null;
  const cartError = cartState?.token === token ? cartState?.error : '';
  const signOut = useCallback(() => {
    setSession(null);
    setCartState(null);
  }, []);
  const api = useMemo(() => createApi(token, signOut), [token, signOut]);
  const refreshCart = useCallback(async (signal) => {
    if (!token) return;
    try {
      const latest = await api('/cart', { signal });
      if (!signal?.aborted) {
        setCartState(previous => ({ token, error: '', cart: previous?.token === token &&
          previous.cart?.revision > latest.revision ? previous.cart : latest }));
      }
    } catch (error) {
      if (!signal?.aborted) setCartState(previous => ({ token, error: error.message,
        cart: previous?.token === token ? previous.cart : null }));
    }
  }, [api, token]);

  useEffect(() => {
    const controller = new AbortController();
    refreshCart(controller.signal);
    return () => controller.abort();
  }, [refreshCart]);

  const putItem = useCallback(async (id, qty) => {
    await api('/cart/items/' + id, { method: 'PUT', body: { qty } });
    await refreshCart();
  }, [api, refreshCart]);

  const count = cart?.items.reduce((sum, item) => sum + item.qty, 0) ?? 0;
  return <Store.Provider value={{ api, session, setSession, cart, cartError, refreshCart, putItem }}>
    <a className="skip" href="#main">Skip to content</a>
    <header><div className="shell header-inner">
      <Link className="brand" to="/"><span aria-hidden="true" className="brand-icon">O</span>OrderFlow</Link>
      <nav aria-label="Main navigation"><NavLink to="/" end>Store</NavLink><NavLink to="/orders">My orders</NavLink>
        {session?.role === 'ADMIN' && <NavLink to="/admin">Admin</NavLink>}
      </nav>
      <div className="nav-actions"><NavLink className="cart-link" to="/cart">Cart <span>{count}</span></NavLink>
        {session ? <button className="secondary" onClick={signOut}>Sign out</button> : <NavLink className="button secondary" to="/login">Sign in</NavLink>}
      </div>
    </div></header>
    <main className="shell" id="main">
      <Routes>
        <Route path="/" element={<Shop />} />
        <Route path="/products/:id" element={<Product />} />
        <Route path="/login" element={<Login key="login" />} />
        <Route path="/register" element={<Login key="register" register />} />
        <Route path="/cart" element={<Protected><CartPage /></Protected>} />
        <Route path="/checkout" element={<Protected><Checkout /></Protected>} />
        <Route path="/orders" element={<Protected><OrderList /></Protected>} />
        <Route path="/orders/:id" element={<Protected><OrderDetail /></Protected>} />
        <Route path="/admin" element={<Protected admin><Admin /></Protected>} />
        <Route path="*" element={<section className="panel"><h1>Page not found</h1><Link className="text-link" to="/">Return to store</Link></section>} />
      </Routes>
    </main>
    <footer><div className="shell">OrderFlow <span>Demo store · Prices in INR</span></div></footer>
  </Store.Provider>;
}

createRoot(document.getElementById('root')).render(<BrowserRouter><App /></BrowserRouter>);
