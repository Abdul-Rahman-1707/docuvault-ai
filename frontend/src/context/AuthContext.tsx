import { createContext, useCallback, useContext, useState, type ReactNode } from "react";
import { api, getToken, setToken } from "../api/client";
import type { AuthResponse } from "../api/types";

interface AuthState {
  isAuthenticated: boolean;
  email: string | null;
  login: (email: string, password: string) => Promise<void>;
  register: (email: string, password: string, fullName: string) => Promise<void>;
  logout: () => void;
}

const AuthContext = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [email, setEmail] = useState<string | null>(() =>
    getToken() ? localStorage.getItem("docuvault.email") : null,
  );

  const handleAuth = useCallback((auth: AuthResponse) => {
    setToken(auth.token);
    localStorage.setItem("docuvault.email", auth.email);
    setEmail(auth.email);
  }, []);

  const login = useCallback(
    async (loginEmail: string, password: string) => {
      const auth = await api.post<AuthResponse>("/api/auth/login", {
        email: loginEmail,
        password,
      });
      handleAuth(auth);
    },
    [handleAuth],
  );

  const register = useCallback(
    async (registerEmail: string, password: string, fullName: string) => {
      const auth = await api.post<AuthResponse>("/api/auth/register", {
        email: registerEmail,
        password,
        fullName,
      });
      handleAuth(auth);
    },
    [handleAuth],
  );

  const logout = useCallback(() => {
    setToken(null);
    localStorage.removeItem("docuvault.email");
    setEmail(null);
  }, []);

  return (
    <AuthContext.Provider
      value={{ isAuthenticated: email !== null, email, login, register, logout }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error("useAuth must be used within AuthProvider");
  }
  return ctx;
}
