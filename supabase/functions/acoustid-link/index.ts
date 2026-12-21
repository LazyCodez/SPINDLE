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
    return reply({ error: "The server is missing a required configuration secret." }, 500);
  }

  const userClient = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: authorization } },
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const { data: { user }, error: userError } = await userClient.auth.getUser();
  if (userError || !user) return reply({ error: "Your SPINDLE session is invalid. Sign in again." }, 401);

  const admin = createClient(supabaseUrl, serviceRoleKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  let action = "";
  try {
    const body = await req.json();
    action = String(body?.action ?? "");
  } catch {
    return reply({ error: "Invalid request body." }, 400);
  }

  if (action === "start") {
    const { data: existing, error: readError } = await admin
      .from("acoustid_connections")
      .select("state")
      .eq("user_id", user.id)
      .maybeSingle();
    if (readError) return reply({ error: "Could not check your existing AcoustID connection." }, 500);
    if (existing?.state === "approved") return reply({ state: "approved", alreadyConnected: true });

    const params = new URLSearchParams({
      device: "SPINDLE",
      return_url: "https://lazycodez.github.io/SPINDLE/",
    });
    const response = await fetch("https://api.acoustid.org/v2/user/request_link", {
      method: "POST",
      headers: {
        "Acoustid-App-Key": appKey,
        "Content-Type": "application/x-www-form-urlencoded",
      },
      body: params,
    });
    const result = await response.json();
    if (!response.ok || result.status !== "ok" || !result.user?.apikey || !result.user?.link?.url) {
      return reply({ error: result.error?.message ?? "AcoustID could not start the connection. Try again later." }, 502);
    }

    const expiresAt = result.user.link.expires ?? null;
    const { error: saveError } = await admin.from("acoustid_connections").upsert({
      user_id: user.id,
      user_key: result.user.apikey,
      state: "pending",
      expires_at: expiresAt,
      updated_at: new Date().toISOString(),
    }, { onConflict: "user_id" });
    if (saveError) return reply({ error: "Could not securely save the pending connection." }, 500);

    return reply({
      state: "pending",
      url: result.user.link.url,
      code: result.user.link.code,
      expiresAt,
    });
  }

  if (action === "status") {
    const { data: connection, error: readError } = await admin
      .from("acoustid_connections")
      .select("user_key,state,expires_at")
      .eq("user_id", user.id)
      .maybeSingle();
    if (readError) return reply({ error: "Could not read your AcoustID connection." }, 500);
    if (!connection) return reply({ state: "disconnected" });

    const response = await fetch("https://api.acoustid.org/v2/user/link_status", {
      method: "POST",
      headers: {
        "Acoustid-App-Key": appKey,
        "Acoustid-User-Key": connection.user_key,
      },
    });
    const result = await response.json();
    const state = result.key?.state;
    if (!response.ok || result.status !== "ok" || !state) {
      return reply({ error: result.error?.message ?? "AcoustID could not check the connection status." }, 502);
    }

    if (state === "approved") {
      await admin.from("acoustid_connections").update({
        state: "approved",
        updated_at: new Date().toISOString(),
      }).eq("user_id", user.id);
      return reply({ state: "approved" });
    }
    if (state === "pending") return reply({ state: "pending", expiresAt: connection.expires_at });

    await admin.from("acoustid_connections").delete().eq("user_id", user.id);
    return reply({ state: state === "declined" ? "declined" : "expired" });
  }

  if (action === "disconnect") {
    const { error } = await admin.from("acoustid_connections").delete().eq("user_id", user.id);
    if (error) return reply({ error: "Could not disconnect AcoustID right now." }, 500);
    return reply({ state: "disconnected" });
  }

  return reply({ error: "Unknown action." }, 400);
});
