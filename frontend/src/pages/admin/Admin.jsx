import clsx from "clsx";
import { Bot, Gavel, LayoutGrid, Network, Scale, ShieldAlert, Users, Workflow } from "lucide-react";
import { NavLink, Navigate, Route, Routes } from "react-router-dom";
import { Container } from "../../components/Layout";
import Overview from "./Overview";
import ClusterView from "./ClusterView";
import Transactions from "./Transactions";
import Moderation from "./Moderation";
import Fraud from "./Fraud";
import UsersAdmin from "./UsersAdmin";
import Disputes from "./Disputes";
import Copilot from "./Copilot";

const NAV = [
  { to: "overview", label: "Overview", icon: LayoutGrid },
  { to: "cluster", label: "Cluster", icon: Network },
  { to: "transactions", label: "Settlements (2PC)", icon: Workflow },
  { to: "copilot", label: "Ops copilot", icon: Bot },
  { to: "moderation", label: "Moderation", icon: Gavel },
  { to: "fraud", label: "Trust & safety", icon: ShieldAlert },
  { to: "disputes", label: "Disputes", icon: Scale },
  { to: "users", label: "Users", icon: Users },
];

export default function Admin() {
  return (
    <Container className="pt-8">
      <div className="grid lg:grid-cols-[14rem_1fr] gap-8">
        <aside className="lg:sticky lg:top-24 h-fit">
          <h1 className="text-2xl font-bold mb-4 flex items-center gap-2">Console</h1>
          <nav className="flex lg:flex-col gap-1 overflow-x-auto scrollbar-none">
            {NAV.map((n) => (
              <NavLink key={n.to} to={n.to} className={({ isActive }) => clsx("flex items-center gap-2.5 px-3 py-2 rounded-lg text-sm whitespace-nowrap",
                isActive ? "bg-plush text-paper" : "text-mist hover:text-paper")}>
                <n.icon className="size-4" />{n.label}
              </NavLink>
            ))}
          </nav>
        </aside>
        <div className="min-w-0">
          <Routes>
            <Route index element={<Navigate to="overview" replace />} />
            <Route path="overview" element={<Overview />} />
            <Route path="cluster" element={<ClusterView />} />
            <Route path="transactions" element={<Transactions />} />
            <Route path="copilot" element={<Copilot />} />
            <Route path="moderation" element={<Moderation />} />
            <Route path="fraud" element={<Fraud />} />
            <Route path="disputes" element={<Disputes />} />
            <Route path="users" element={<UsersAdmin />} />
          </Routes>
        </div>
      </div>
    </Container>
  );
}

export function Head({ title, sub, children }) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-4 mb-6">
      <div><h2 className="text-3xl font-bold">{title}</h2>{sub && <p className="text-mist mt-1">{sub}</p>}</div>
      {children && <div className="flex flex-wrap gap-2">{children}</div>}
    </div>
  );
}
