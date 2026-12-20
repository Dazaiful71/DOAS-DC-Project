import { lazy, Suspense } from "react";
import { Navigate, Route, Routes, useLocation } from "react-router-dom";
import { Layout } from "./components/Layout";
import { PageLoader } from "./components/ui";
import { useAuth } from "./lib/auth";
import Home from "./pages/Home";

const Explore = lazy(() => import("./pages/Explore"));
const Auction = lazy(() => import("./pages/Auction"));
const Sell = lazy(() => import("./pages/Sell"));
const Dashboard = lazy(() => import("./pages/Dashboard"));
const WalletPage = lazy(() => import("./pages/Wallet"));
const Orders = lazy(() => import("./pages/Orders"));
const Profile = lazy(() => import("./pages/Profile"));
const AuthPage = lazy(() => import("./pages/AuthPage"));
const HowItWorks = lazy(() => import("./pages/HowItWorks"));
const Cluster = lazy(() => import("./pages/Cluster"));
const Replay = lazy(() => import("./pages/Replay"));
const Admin = lazy(() => import("./pages/admin/Admin"));
const NotFound = lazy(() => import("./pages/NotFound"));

function RequireAuth({ children, admin }) {
  const { user, loading } = useAuth();
  const loc = useLocation();
  if (loading) return <PageLoader />;
  if (!user) return <Navigate to={`/login?next=${encodeURIComponent(loc.pathname + loc.search)}`} replace />;
  if (admin && user.role !== "ADMIN") return <Navigate to="/" replace />;
  return children;
}

export default function App() {
  return (
    <Suspense fallback={<PageLoader />}>
      <Routes>
        <Route element={<Layout />}>
          <Route index element={<Home />} />
          <Route path="explore" element={<Explore />} />
          <Route path="auctions/:id" element={<Auction />} />
          <Route path="auctions/:id/replay" element={<Replay />} />
          <Route path="cluster" element={<Cluster />} />
          <Route path="users/:id" element={<Profile />} />
          <Route path="how-it-works" element={<HowItWorks />} />
          <Route path="sell" element={<RequireAuth><Sell /></RequireAuth>} />
          <Route path="auctions/:id/edit" element={<RequireAuth><Sell /></RequireAuth>} />
          <Route path="dashboard" element={<RequireAuth><Dashboard /></RequireAuth>} />
          <Route path="wallet" element={<RequireAuth><WalletPage /></RequireAuth>} />
          <Route path="orders" element={<RequireAuth><Orders /></RequireAuth>} />
          <Route path="admin/*" element={<RequireAuth admin><Admin /></RequireAuth>} />
          <Route path="*" element={<NotFound />} />
        </Route>
        <Route path="login" element={<AuthPage mode="login" />} />
        <Route path="register" element={<AuthPage mode="register" />} />
      </Routes>
    </Suspense>
  );
}
