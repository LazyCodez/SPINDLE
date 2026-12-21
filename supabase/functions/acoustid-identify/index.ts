import { createClient } from "npm:@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "https://lazycodez.github.io",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};

function reply(body: Record<string, unknown>, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: corsHeaders });
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return reply({ error: "Method not allowed." }, 405);
  const authorization = req.headers.get("Authorization");
  if (!authorization?.startsWith("Bearer ")) return reply({ error: "Sign in to SPINDLE first." }, 401);

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  const appKey = Deno.env.get("ACOUSTID_APP_KEY");
  if (!supabaseUrl || !anonKey || !serviceRoleKey || !appKey) {
    return reply({ error: "The recognition service is missing a server configuration secret." }, 500);
  }

  const userClient = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: authorization } },
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const { data: { user }, error: userError } = await userClient.auth.getUser();
  if (userError || !user) return reply({ error: "Your SPINDLE session is invalid. Sign in again." }, 401);

  let body: Record<string, unknown>;
  try { body = await req.json(); }
  catch { return reply({ error: "Invalid request body." }, 400); }

  const fingerprint = String(body.fingerprint ?? "");
  const duration = Number(body.duration);
  if (!fingerprint || fingerprint.length > 100000 || !Number.isFinite(duration) || duration < 5 || duration > 7200) {
    return reply({ error: "The audio fingerprint or duration is invalid." }, 400);
  }

  const admin = createClient(supabaseUrl, serviceRoleKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const { data: connection, error: connectionError } = await admin
    .from("acoustid_connections")
    .select("user_key,state")
    .eq("user_id", user.id)
    .maybeSingle();
  if (connectionError) return reply({ error: "Could not check your AcoustID connection." }, 500);
  if (!connection || connection.state !== "approved") {
    return reply({ error: "Connect and approve AcoustID in your SPINDLE account first." }, 403);
  }

  const params = new URLSearchParams({ duration: String(Math.round(duration)), fingerprint });
  params.set("meta", "recordings+releasegroups+releases");
  const response = await fetch("https://api.acoustid.org/v2/lookup", {
    method: "POST",
    headers: {
      "Acoustid-App-Key": appKey,
      "Acoustid-User-Key": connection.user_key,
      "Content-Type": "application/x-www-form-urlencoded",
    },
    body: params,
  });
  let result: any;
  try { result = await response.json(); }
  catch { return reply({ error: "AcoustID returned an unreadable response." }, 502); }
  if (!response.ok || result.status !== "ok") {
    console.error("AcoustID lookup error:", response.status, result.error?.message ?? result.status);
    return reply({ error: result.error?.message ?? "AcoustID lookup failed." }, 502);
  }
  console.info("AcoustID lookup completed; result count:", (result.results ?? []).length);

  const rawResults = result.results ?? [];
  const resultSummary = rawResults.map((item: any) => ({
    score: Number(item.score) || 0,
    recordingCount: Array.isArray(item.recordings) ? item.recordings.length : 0,
  }));
  const bestScore = resultSummary.length ? Math.max(...resultSummary.map((item: any) => item.score)) : null;
  const recordingCount = resultSummary.reduce((total: number, item: any) => total + item.recordingCount, 0);
  console.info("AcoustID candidate diagnostics:", JSON.stringify({
    resultCount: rawResults.length, bestScore, recordingCount, minimumScore: 0.75,
  }));

  const candidates = rawResults
    .filter((item: any) => Number(item.score) >= 0.75)
    .flatMap((item: any) => (item.recordings ?? []).map((recording: any) => ({ score: Number(item.score), recording })))
    .sort((a: any, b: any) => b.score - a.score);
  const match = candidates[0];
  if (!match) {
    return reply({
      matched: false,
      diagnostics: {
        result_count: rawResults.length,
        best_score: bestScore,
        recording_count: recordingCount,
        minimum_score: 0.75,
      },
    });
  }
  console.info("AcoustID recording candidate selected; score:", match.score);

  const recording = match.recording;
  const artist = (recording.artists ?? []).map((item: any) => item.name).filter(Boolean).join(", ");
  const release = (recording.releases ?? [])[0];
  const releaseGroup = (recording.releasegroups ?? [])[0];
  const releaseId = release?.id ?? null;
  const releaseGroupId = releaseGroup?.id ?? null;
  let coverUrl: string | null = null;
  if (releaseId) coverUrl = `https://coverartarchive.org/release/${encodeURIComponent(releaseId)}/front-250`;
  else if (releaseGroupId) coverUrl = `https://coverartarchive.org/release-group/${encodeURIComponent(releaseGroupId)}/front-250`;

  return reply({
    matched: true,
    score: match.score,
    recording_id: recording.id ?? null,
    title: recording.title ?? null,
    artist: artist || null,
    album: release?.title ?? releaseGroup?.title ?? null,
    release_id: releaseId,
    cover_url: coverUrl,
  });
});