export interface Env {
  FIREBASE_PROJECT_ID: string;
  FCM_SERVICE_ACCOUNT_JSON: string;
}

interface ServiceAccount {
  client_email: string;
  private_key: string;
  token_uri?: string;
}

const GOOGLE_JWKS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";

function base64UrlEncode(data: ArrayBuffer | Uint8Array | string): string {
  const bytes =
    typeof data === "string"
      ? new TextEncoder().encode(data)
      : data instanceof Uint8Array
      ? data
      : new Uint8Array(data);
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function base64UrlDecode(str: string): Uint8Array {
  const padded = str.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((str.length + 3) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function pemToArrayBuffer(pem: string): ArrayBuffer {
  const body = pem.replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  const binary = atob(body);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes.buffer;
}

async function verifyFirebaseIdToken(token: string, projectId: string): Promise<string | null> {
  const parts = token.split(".");
  if (parts.length !== 3) return null;

  const header = JSON.parse(new TextDecoder().decode(base64UrlDecode(parts[0]))) as {
    kid?: string;
    alg?: string;
  };
  const payload = JSON.parse(new TextDecoder().decode(base64UrlDecode(parts[1]))) as {
    iss?: string;
    aud?: string;
    exp?: number;
    sub?: string;
  };

  const now = Math.floor(Date.now() / 1000);
  if (
    header.alg !== "RS256" ||
    !header.kid ||
    payload.aud !== projectId ||
    payload.iss !== `https://securetoken.google.com/${projectId}` ||
    !payload.exp ||
    payload.exp <= now ||
    !payload.sub
  ) {
    return null;
  }

  const jwksRes = await fetch(GOOGLE_JWKS_URL);
  if (!jwksRes.ok) return null;
  const jwks = (await jwksRes.json()) as { keys: (JsonWebKey & { kid?: string })[] };
  const jwk = jwks.keys.find((k) => k.kid === header.kid);
  if (!jwk) return null;

  const key = await crypto.subtle.importKey(
    "jwk",
    jwk,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"]
  );
  const valid = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5",
    key,
    base64UrlDecode(parts[2]),
    new TextEncoder().encode(`${parts[0]}.${parts[1]}`)
  );
  return valid ? payload.sub : null;
}

async function getFcmAccessToken(sa: ServiceAccount): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const tokenUri = sa.token_uri || "https://oauth2.googleapis.com/token";
  const header = base64UrlEncode(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = base64UrlEncode(
    JSON.stringify({
      iss: sa.client_email,
      scope: "https://www.googleapis.com/auth/firebase.messaging",
      aud: tokenUri,
      iat: now,
      exp: now + 3600,
    })
  );
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToArrayBuffer(sa.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(`${header}.${claim}`)
  );
  const jwt = `${header}.${claim}.${base64UrlEncode(sig)}`;
  const res = await fetch(tokenUri, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: jwt,
    }),
  });
  if (!res.ok) throw new Error(`OAuth token exchange failed: ${res.status}`);
  const data = (await res.json()) as { access_token: string };
  return data.access_token;
}

async function sendFcmV1(
  env: Env,
  targetToken: string,
  title: string,
  body: string,
  data: Record<string, string>,
  highPriority: boolean,
  dataOnly: boolean = false
): Promise<Response> {
  const sa = JSON.parse(env.FCM_SERVICE_ACCOUNT_JSON) as ServiceAccount;
  const accessToken = await getFcmAccessToken(sa);
  const fcmUrl = `https://fcm.googleapis.com/v1/projects/${env.FIREBASE_PROJECT_ID}/messages:send`;
  const message: Record<string, unknown> = {
    token: targetToken,
    data,
    android: {
      priority: highPriority ? "HIGH" : "NORMAL",
      ...(dataOnly ? { ttl: "35s" } : {}),
    },
  };
  if (!dataOnly) {
    message.notification = { title, body };
  }
  return fetch(fcmUrl, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ message }),
  });
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const corsHeaders = {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type, Authorization",
    };

    if (request.method === "OPTIONS") {
      return new Response(null, { headers: corsHeaders });
    }

    if (url.pathname === "/health") {
      return Response.json({ status: "ok", version: "2.0.0" }, { headers: corsHeaders });
    }

    const authHeader = request.headers.get("Authorization") || "";
    if (!authHeader.startsWith("Bearer ")) {
      return Response.json({ error: "Unauthorized" }, { status: 401, headers: corsHeaders });
    }
    const idToken = authHeader.slice(7).trim();
    const uid = await verifyFirebaseIdToken(idToken, env.FIREBASE_PROJECT_ID);
    if (!uid) {
      return Response.json({ error: "Invalid Firebase ID token" }, { status: 401, headers: corsHeaders });
    }

    if (url.pathname === "/v1/push/message" && request.method === "POST") {
      const body = await request.json<{
        targetToken: string;
        chatId: string;
        title: string;
        body: string;
      }>();
      if (!body.targetToken || !body.chatId || !body.title) {
        return Response.json({ error: "Invalid payload" }, { status: 400, headers: corsHeaders });
      }
      const res = await sendFcmV1(
        env,
        body.targetToken,
        body.title,
        body.body || "New message",
        { type: "message", chatId: body.chatId, senderUid: uid },
        false
      );
      return Response.json({ ok: res.ok, status: res.status }, { status: res.ok ? 200 : 502, headers: corsHeaders });
    }

    if (url.pathname === "/v1/push/call" && request.method === "POST") {
      const body = await request.json<{
        targetToken: string;
        callId: string;
        chatId: string;
        callerName: string;
        isVideo: boolean;
      }>();
      if (!body.targetToken || !body.callId || !body.chatId) {
        return Response.json({ error: "Invalid payload" }, { status: 400, headers: corsHeaders });
      }
      const res = await sendFcmV1(
        env,
        body.targetToken,
        body.callerName || "Incoming Call",
        body.isVideo ? "Incoming video call" : "Incoming audio call",
        {
          type: "incoming_call",
          callId: body.callId,
          chatId: body.chatId,
          callerName: body.callerName || "Incoming Call",
          isVideo: String(Boolean(body.isVideo)),
          callerUid: uid,
        },
        true,
        true
      );
      return Response.json({ ok: res.ok, status: res.status }, { status: res.ok ? 200 : 502, headers: corsHeaders });
    }

    return Response.json({ error: "Not Found" }, { status: 404, headers: corsHeaders });
  },
};
