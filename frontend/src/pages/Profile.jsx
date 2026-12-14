import { MapPin, Pencil } from "lucide-react";
import { useState } from "react";
import { useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { api, put } from "../lib/api";
import { useAuth } from "../lib/auth";
import { ago } from "../lib/format";
import { Container } from "../components/Layout";
import { CardGrid } from "../components/AuctionCard";
import { Avatar, Button, Empty, Modal, PageLoader, Stars } from "../components/ui";

export default function Profile() {
  const { id } = useParams();
  const { user, refresh } = useAuth();
  const qc = useQueryClient();
  const { data, isLoading, error } = useQuery({ queryKey: ["profile", id], queryFn: () => api(`/api/users/${id}/profile`) });
  const [edit, setEdit] = useState(false);
  const [form, setForm] = useState({});
  const save = useMutation({
    mutationFn: () => put("/api/me/profile", form),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ["profile", id] }); refresh(); setEdit(false); toast.success("Profile updated"); },
    onError: (e) => toast.error(e.message),
  });
  if (isLoading) return <PageLoader />;
  if (error) return <Container className="py-20"><Empty title="Profile not found" /></Container>;
  const u = data.user;
  const mine = user?.id === u.id;
  return (
    <Container className="pt-10">
      <div className="flex flex-col sm:flex-row sm:items-end gap-6">
        <Avatar user={u} size="size-24 text-3xl" />
        <div className="flex-1">
          <h1 className="text-4xl sm:text-5xl font-bold">{u.displayName}</h1>
          <div className="mt-2 flex flex-wrap items-center gap-x-4 gap-y-1 text-mist text-sm">
            <span>@{u.username}</span>
            <Stars value={u.ratingAvg} count={u.ratingCount} />
            {data.location && <span className="flex items-center gap-1"><MapPin className="size-3.5" />{data.location}</span>}
            <span>Member since {new Date(u.memberSince).toLocaleDateString("en-IN", { month: "long", year: "numeric" })}</span>
          </div>
          {data.bio && <p className="mt-3 max-w-2xl">{data.bio}</p>}
        </div>
        {mine && <Button variant="ghost" onClick={() => { setForm({ displayName: u.displayName, bio: data.bio ?? "", location: data.location ?? "" }); setEdit(true); }}><Pencil className="size-4" />Edit profile</Button>}
      </div>
      <div className="mt-8 flex gap-8 text-sm">
        <div><span className="font-display text-3xl font-semibold num">{data.itemsSold}</span><span className="text-mist ml-2">sold</span></div>
        <div><span className="font-display text-3xl font-semibold num">{data.activeListings}</span><span className="text-mist ml-2">live now</span></div>
      </div>
      <h2 className="text-2xl font-semibold mt-12 mb-5">Listings</h2>
      {data.listings.length ? <CardGrid items={data.listings} /> : <Empty title="No listings yet" />}
      <h2 className="text-2xl font-semibold mt-14 mb-5">What buyers say</h2>
      {data.ratings.length === 0 ? <p className="text-mist">No ratings yet.</p> : (
        <div className="grid md:grid-cols-2 gap-4">
          {data.ratings.map((r) => (
            <div key={r.id} className="panel p-5">
              <div className="flex items-center justify-between"><Stars value={r.stars} /><span className="text-xs text-haze">{ago(r.createdAt)}</span></div>
              {r.comment && <p className="mt-2">{r.comment}</p>}
              <p className="text-[13px] text-haze mt-2">{r.rater?.displayName}</p>
            </div>
          ))}
        </div>
      )}
      <Modal open={edit} onClose={() => setEdit(false)} title="Edit profile">
        <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
          <div><label className="label">Display name</label><input className="field" value={form.displayName ?? ""} onChange={(e) => setForm({ ...form, displayName: e.target.value })} /></div>
          <div><label className="label">Location</label><input className="field" value={form.location ?? ""} onChange={(e) => setForm({ ...form, location: e.target.value })} /></div>
          <div><label className="label">Bio</label><textarea className="field min-h-24" value={form.bio ?? ""} onChange={(e) => setForm({ ...form, bio: e.target.value })} /></div>
          <Button type="submit" className="w-full" loading={save.isPending}>Save</Button>
        </form>
      </Modal>
    </Container>
  );
}
