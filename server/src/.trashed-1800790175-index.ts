export interface Env {
  FIREBASE_PROJECT_ID: string;
  CLOUDINARY_CLOUD_NAME: string;
  CLOUDINARY_API_KEY: string;
  CLOUDINARY_API_SECRET: string;
  FCM_SERVICE_ACCOUNT_JSON: string;
  LIVEKIT_URL?: string;
  LIVEKIT_API_KEY?: string;
  LIVEKIT_API_SECRET?: string;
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
      return Response.json({ status: "ok", version: "1.1.1" }, { headers: corsHeaders });
    }

    const authHeader = request.headers.get("Authorization") || "";
    if (!authHeader.startsWith("Bearer ")) {
      return Response.json({ error: "Unauthorized" }, { status: 401, headers: corsHeaders });
    }

    if (url.pathname === "/v1/upload-signature" && request.method === "POST") {
      const timestamp = Math.floor(Date.now() / 1000);
      const folder = "vm-communication/avatars";
      const toSign = `folder=${folder}&timestamp=${timestamp}${env.CLOUDINARY_API_SECRET}`;
      const digest = await crypto.subtle.digest("SHA-1", new TextEncoder().encode(toSign));
      const signature = Array.from(new Uint8Array(digest))
        .map((b) => b.toString(16).padStart(2, "0"))
        .join("");

      return Response.json(
        {
          cloudName: env.CLOUDINARY_CLOUD_NAME,
          apiKey: env.CLOUDINARY_API_KEY,
          timestamp,
          folder,
          signature,
        },
        { headers: corsHeaders }
      );
    }

    if (url.pathname === "/v1/livekit/token" && request.method === "POST") {
      const body = await request.json<{ roomName: string; participantName: string }>();
      if (!body.roomName || !body.participantName) {
        return Response.json({ error: "Missing roomName or participantName" }, { status: 400, headers: corsHeaders });
      }
      return Response.json(
        {
          url: env.LIVEKIT_URL || "wss://your-project.livekit.cloud",
          roomName: body.roomName,
          configured: Boolean(env.LIVEKIT_API_KEY && env.LIVEKIT_API_SECRET),
        },
        { headers: corsHeaders }
      );
    }

    if (url.pathname === "/v1/push/message" && request.method === "POST") {
      const body = await request.json<{ targetToken: string; chatId: string; title: string; body: string }>();
      if (!body.targetToken || !body.chatId) {
        return Response.json({ error: "Invalid payload" }, { status: 400, headers: corsHeaders });
      }
      return Response.json({ queued: true, chatId: body.chatId }, { headers: corsHeaders });
    }

    return Response.json({ error: "Not Found" }, { status: 404, headers: corsHeaders });
  },
};
