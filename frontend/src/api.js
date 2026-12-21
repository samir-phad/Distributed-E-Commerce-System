export function createApi(token, onExpired) {
  return async (path, options = {}) => {
    const { body, headers, ...rest } = options;
    const response = await fetch('/api' + path, {
      ...rest,
      headers: {
        ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
        ...(token ? { Authorization: 'Bearer ' + token } : {}),
        ...headers
      },
      body: body === undefined ? undefined : JSON.stringify(body)
    });
    if (response.status === 204) return undefined;
    const data = await response.json().catch(() => null);
    if (!response.ok) {
      if (response.status === 401 && token) onExpired();
      throw new Error(data?.message || (response.status === 401 ? 'Please sign in.' :
        response.status === 403 ? 'You do not have access to this page.' :
        response.status === 400 ? 'Check the form fields and try again.' :
        'Request failed. Try again in a moment.'));
    }
    return data;
  };
}

export const money = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' });
export const dateTime = new Intl.DateTimeFormat('en-IN', { dateStyle: 'medium', timeStyle: 'short' });
export const terminal = status => status === 'CONFIRMED' || status === 'CANCELLED';
