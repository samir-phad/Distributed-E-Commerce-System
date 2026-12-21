import { useCallback, useEffect, useState } from 'react';
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { LoadState, useLoad, useStore } from './context';
import { money } from './api';

function AddButton({ product, available }) {
  const { session, putItem, cart } = useStore();
  const navigate = useNavigate();
  const location = useLocation();
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState(null);
  const quantity = cart?.items.find(item => item.productId === product.id)?.qty ?? 0;

  async function add() {
    if (!session) {
      navigate('/login', { state: { from: location.pathname + location.search } });
      return;
    }
    setBusy(true);
    setFeedback(null);
    try {
      await putItem(product.id, quantity + 1);
      setFeedback({ text: 'Added to your cart.' });
    } catch (error) {
      setFeedback({ text: error.message, error: true });
    } finally {
      setBusy(false);
    }
  }

  return <div>
    <button disabled={busy || available <= quantity || quantity >= 99} onClick={add}>
      {busy ? 'Adding…' : available === 0 ? 'Out of stock' : available <= quantity || quantity >= 99 ? 'Cart limit reached' : 'Add to cart'}
    </button>
    {feedback && <p className={feedback.error ? 'error inline' : 'inline'} role={feedback.error ? 'alert' : 'status'}>{feedback.text}</p>}
  </div>;
}

function StockLabel({ count }) {
  return <span className={'stock ' + (count ? '' : 'out')}>{count ? count + ' in stock' : 'Out of stock'}</span>;
}

export function Shop() {
  const { api } = useStore();
  const [search, setSearch] = useSearchParams();
  const q = search.get('q') || '';
  const category = search.get('category') || '';
  const sort = search.get('sort') || 'name';
  const page = Math.max(0, Number(search.get('page')) || 0);
  const [query, setQuery] = useState(q);
  useEffect(() => setQuery(q), [q]);
  const filters = new URLSearchParams({ q, category, sort, page: String(page) }).toString();
  const products = useLoad(useCallback(async signal => {
    const [catalog, stock, categories] = await Promise.all([
      api('/products?' + filters, { signal }), api('/products/stock', { signal }), api('/products/categories', { signal })
    ]);
    return { ...catalog, stock: new Map(stock.map(item => [item.productId, item.available])), categories };
  }, [api, filters]));

  function filter(change) {
    setSearch(Object.fromEntries(Object.entries({ q, category, sort, page: 0, ...change }).filter(([, value]) => value)));
  }

  return <>
    <section className="hero">
      <div>
        <p className="eyebrow">OrderFlow Store</p>
        <h1>Tech for your<br />everyday setup.</h1>
        <p>Browse computers, audio gear, and accessories for work, study, and home.</p>
        <a className="button hero-button" href="#catalog">Explore products</a>
      </div>
      <div className="hero-art" aria-hidden="true"><span /><span /><span /></div>
    </section>
    <section id="catalog" className="section">
      <div className="section-title"><h2>All products</h2>{products.data && <span>{products.data.items.length} shown</span>}</div>
      <form className="filters" onSubmit={event => { event.preventDefault(); filter({ q: query.trim() }); }}>
        <label>Search products<input type="search" placeholder="Try laptop or wireless" value={query} maxLength={100} onChange={event => setQuery(event.target.value)} /></label>
        <label>Category<select value={category} onChange={event => filter({ category: event.target.value })}>
          <option value="">All categories</option>
          {(products.data?.categories || (category ? [category] : [])).map(value => <option key={value}>{value}</option>)}
        </select></label>
        <label>Sort by<select value={sort} onChange={event => filter({ sort: event.target.value })}>
          <option value="name">Name</option><option value="price-asc">Price low to high</option><option value="price-desc">Price high to low</option>
        </select></label>
        <button type="submit">Search</button>
      </form>
      <LoadState {...products} />
      {products.data && <>
        {!products.data.items.length && <p className="panel">No products match your search.</p>}
        <div className="product-grid">
          {products.data.items.map(product => {
            const available = products.data.stock.get(product.id) ?? 0;
            return <article className="product-card" key={product.id}>
              <div className="card-meta"><span className="eyebrow">{product.category}</span><StockLabel count={available} /></div>
              <h3><Link to={'/products/' + product.id}>{product.name}</Link></h3>
              <p>{product.description}</p>
              <strong className="price">{money.format(product.price)}</strong>
              <div className="card-actions"><AddButton product={product} available={available} /><Link className="text-link" to={'/products/' + product.id}>Details</Link></div>
            </article>;
          })}
        </div>
        {(page > 0 || products.data.hasNext) && <div className="actions pagination">
          <button className="secondary" disabled={page === 0} onClick={() => filter({ page: page - 1 })}>Previous</button>
          <span>Page {page + 1}</span>
          <button className="secondary" disabled={!products.data.hasNext} onClick={() => filter({ page: page + 1 })}>Next</button>
        </div>}
      </>}
    </section>
  </>;
}

export function Product() {
  const { id } = useParams();
  const { api } = useStore();
  const result = useLoad(useCallback(async signal => {
    const [product, stock] = await Promise.all([api('/products/' + id, { signal }), api('/products/stock', { signal })]);
    return { product, available: stock.find(item => item.productId === id)?.available ?? 0 };
  }, [api, id]));
  return <>
    <Link className="text-link" to="/">← Back to products</Link>
    <LoadState {...result} />
    {result.data && <article className="panel detail">
      <div className="card-meta"><span className="eyebrow">{result.data.product.category}</span><StockLabel count={result.data.available} /></div>
      <h1>{result.data.product.name}</h1>
      <p>{result.data.product.description}</p>
      <p className="muted">SKU {result.data.product.sku}</p>
      <p className="price">{money.format(result.data.product.price)}</p>
      <AddButton {...result.data} />
    </article>}
  </>;
}
