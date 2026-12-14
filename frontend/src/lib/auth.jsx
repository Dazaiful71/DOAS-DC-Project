import { createContext, useCallback, useContext, useEffect, useMemo } from "react";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { api, post, setUnauthorizedHandler, tokenStore } from "./api";
import { reconnectSocket } from "./socket";

const AuthCtx = createContext(null);

export function AuthProvider({ children }) {
  const qc = useQueryClient();
  const hasToken = !!tokenStore.get();
  const me = useQuery({ queryKey: ["me"], queryFn: () => api("/api/auth/me"), enabled: hasToken, staleTime: 15_000 });

  const finish = useCallback((res) => {
    tokenStore.set(res.token);
    qc.setQueryData(["me"], res.user);
    qc.invalidateQueries();
    reconnectSocket();
    return res.user;
  }, [qc]);

  const logout = useCallback(() => {
    tokenStore.set(null);
    qc.setQueryData(["me"], null);
    qc.clear();
    reconnectSocket();
  }, [qc]);

  useEffect(() => setUnauthorizedHandler(logout), [logout]);

  const value = useMemo(() => ({
    user: hasToken ? me.data ?? null : null,
    loading: hasToken && me.isLoading,
    login: (login, password) => post("/api/auth/login", { login, password }).then(finish),
    register: (form) => post("/api/auth/register", form).then(finish),
    logout,
    refresh: () => qc.invalidateQueries({ queryKey: ["me"] }),
  }), [hasToken, me.data, me.isLoading, finish, logout, qc]);

  return <AuthCtx.Provider value={value}>{children}</AuthCtx.Provider>;
}

export const useAuth = () => useContext(AuthCtx);
