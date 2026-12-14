import clsx from "clsx";
import { useState } from "react";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, post, put } from "../../lib/api";
import { useAuth } from "../../lib/auth";
import { useDebounced } from "../../lib/hooks";
import { dateTime, inr } from "../../lib/format";
import { Avatar, Button } from "../../components/ui";
import { Head } from "./Admin";

export default function UsersAdmin() {
  const qc = useQueryClient();
  const { user: me } = useAuth();
  const [q, setQ] = useState("");
  const dq = useDebounced(q);
  const { data } = useQuery({ queryKey: ["admin-users", dq], queryFn: () => api(`/api/admin/users?q=${encodeURIComponent(dq)}`), placeholderData: keepPreviousData });
  const m = useMutation({
    mutationFn: ({ fn }) => fn(),
    onSuccess: (_, v) => { qc.invalidateQueries({ queryKey: ["admin-users"] }); toast.success(v.done); },
    onError: (e) => toast.error(e.message),
  });
  return (
    <>
      <Head title="Users" sub={data ? `${data.total} accounts` : ""}>
        <input className="field h-9 w-64" placeholder="Search name or email" value={q} onChange={(e) => setQ(e.target.value)} />
      </Head>
      <div className="panel overflow-x-auto">
        <table className="w-full text-sm">
          <thead><tr className="text-left text-[12px] text-haze">{["User", "Role", "Balance", "Signed up from", "Last login from", "Joined", ""].map((h) => <th key={h} className="font-medium px-4 py-3">{h}</th>)}</tr></thead>
          <tbody>
            {(data?.items ?? []).map((u) => (
              <tr key={u.id} className={clsx("border-t border-seam/60", u.banned && "opacity-60")}>
                <td className="px-4 py-3"><div className="flex items-center gap-2.5"><Avatar user={u} /><div><div className="font-medium">@{u.username}{u.banned && <span className="chip bg-live/15 text-live ml-2">suspended</span>}</div><div className="text-[12px] text-haze">{u.email}</div></div></div></td>
                <td className="px-4 py-3">{u.role.toLowerCase()}</td>
                <td className="px-4 py-3 num">{inr(u.balance)}</td>
                <td className="px-4 py-3 num text-mist">{u.registerIp}</td>
                <td className="px-4 py-3 num text-mist">{u.lastLoginIp ?? "—"}</td>
                <td className="px-4 py-3 text-haze whitespace-nowrap">{dateTime(u.createdAt)}</td>
                <td className="px-4 py-3">
                  {u.id !== me.id && (
                    <div className="flex gap-1.5 justify-end">
                      <Button size="sm" variant="ghost" onClick={() => m.mutate({ fn: () => put(`/api/admin/users/${u.id}/role`, { role: u.role === "ADMIN" ? "USER" : "ADMIN" }), done: "Role updated" })}>{u.role === "ADMIN" ? "Make user" : "Make admin"}</Button>
                      <Button size="sm" variant={u.banned ? "soft" : "danger"} onClick={() => m.mutate({ fn: () => post(`/api/admin/users/${u.id}/${u.banned ? "unban" : "ban"}`), done: u.banned ? "Reinstated" : "Suspended" })}>{u.banned ? "Reinstate" : "Suspend"}</Button>
                    </div>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
