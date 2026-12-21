import { createContext, useContext, useEffect, useState } from 'react';

export const Store = createContext(null);
export const useStore = () => useContext(Store);

export function useLoad(load) {
  const [state, setState] = useState({ data: null, error: '', loading: true });
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    setState({ data: null, error: '', loading: true });
    load(controller.signal).then(data => {
      if (!controller.signal.aborted) setState({ data, error: '', loading: false });
    }).catch(error => {
      if (!controller.signal.aborted) setState({ data: null, error: error.message, loading: false });
    });
    return () => controller.abort();
  }, [load, attempt]);
  return { ...state, reload: () => setAttempt(value => value + 1) };
}

export function LoadState({ loading, error, reload }) {
  if (loading) return <p role="status" className="panel">Loading…</p>;
  if (error) return <div className="panel error" role="alert">{error} <button className="secondary" onClick={() => reload()}>Retry</button></div>;
  return null;
}
