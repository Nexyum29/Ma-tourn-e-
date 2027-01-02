// The browser supplies authenticated Firebase operations. No arbitrary UID input.
const collections = ["legacy-stats", "trips", "state"];

export async function eraseAccount({ uid, confirmed, dependencies, now = Date.now }) {
  if (typeof uid !== "string" || !uid || uid.length > 128 || uid.includes("/") || confirmed !== true)
    throw Error("not_confirmed");
  const { currentUid, authTime, lock, list, remove, closeIdentity, report = () => {} } = dependencies;
  function own() {
    if (currentUid() !== uid) throw Error("session_changed");
  }
  async function recent() {
    own();
    const age = now() - await authTime(uid);
    own();
    if (!Number.isFinite(age) || age < -60000 || age > 240000)
      throw Error("reauth_required");
  }
  await recent();
  await lock(uid);
  for (const kind of collections) {
    report(kind);
    // Bounded work: restart with the same identity if a very large history remains.
    for (let pass = 0; ; pass++) {
      own();
      const rows = await list(uid, kind);
      own();
      if (!Array.isArray(rows) || rows.length > 100) throw Error("invalid_batch");
      if (!rows.length) break;
      if (pass >= 150) throw Error("more_rows");
      await remove(uid, kind, rows);
    }
  }
  await recent();
  report("closing");
  await closeIdentity(uid);
}
