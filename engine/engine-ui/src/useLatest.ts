import { useRef } from 'react';

/** Keeps the latest value in a ref so effects need not depend on its identity. */
export function useLatest<T>(value: T) {
  const ref = useRef(value);
  ref.current = value;
  return ref;
}
