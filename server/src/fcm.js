// Firebase Cloud Messaging HTTP v1 sender for Cloudflare Workers.
// FCM_SERVICE_ACCOUNT_JSON is a Cloudflare secret containing the Firebase service-account JSON.
let cachedToken = null;
let cachedTokenUntil = 0;

const b64url = bytes => btoa(String.fromCharCode(...new Uint8Array(bytes)))
  .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
const utf8b64url = text => b64url(new TextEncoder().encode(text));

async function accessToken(serviceAccount) {
  const now = Math.floor(Date.now() / 1000);
  if (cachedToken && cachedTokenUntil > now + 60) return cachedToken;
  const pem = serviceAccount.private_key.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, '');
  const der = Uint8Array.from(atob(pem), c => c.charCodeAt(0));
  const key = await crypto.subtle.importKey('pkcs8', der, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
  const head = utf8b64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const claim = utf8b64url(JSON.stringify({
    iss: serviceAccount.client_email,
    scope: 'https://www.googleapis.com/auth/firebase.messaging',
    aud: 'https://oauth2.googleapis.com/token',
    iat: now,
    exp: now + 3600,
  }));
  const unsigned = head + '.' + claim;
  const sig = await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, new TextEncoder().encode(unsigned));
  const assertion = unsigned + '.' + b64url(sig);
  const response = await fetch('https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion }),
  });
  if (!response.ok) throw new Error('FCM OAuth token request failed: ' + response.status);
  const data = await response.json();
  cachedToken = data.access_token;
  cachedTokenUntil = now + Number(data.expires_in || 3600);
  return cachedToken;
}

export async function pushUsers(env, userIds, data = {}) {
  if (!env.FCM_SERVICE_ACCOUNT_JSON) return { sent: 0, skipped: true };
  const sa = typeof env.FCM_SERVICE_ACCOUNT_JSON === 'string'
    ? JSON.parse(env.FCM_SERVICE_ACCOUNT_JSON) : env.FCM_SERVICE_ACCOUNT_JSON;
  if (!sa.project_id || !sa.private_key || !sa.client_email) throw new Error('invalid FCM service account secret');
  const ids = [...new Set(userIds)].filter(Boolean);
  let sent = 0;
  const token = await accessToken(sa);
  for (const userId of ids) {
    const rows = await env.DB.prepare("SELECT d.id,d.token FROM device_tokens d JOIN users u ON u.id=d.user_id WHERE d.user_id=? AND u.account_status='active'").bind(userId).all();
    for (const row of rows.results || []) {
      const response = await fetch(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
        method: 'POST',
        headers: { authorization: 'Bearer ' + token, 'content-type': 'application/json' },
        body: JSON.stringify({ message: {
          token: row.token,
          // Data-only push: NyxMessagingService creates a local notification with a deep-link.
          // No message body, usernames, or private media metadata is sent through FCM.
          data: Object.fromEntries(Object.entries(data).map(([k, v]) => [k, String(v)])),
          android: { priority: 'HIGH', ttl: '86400s' },
        } }),
      });
      if (response.ok) sent += 1;
      else if (response.status === 404 || response.status === 400) {
        const error = await response.text();
        if (error.includes('UNREGISTERED') || error.includes('INVALID_ARGUMENT')) {
          await env.DB.prepare('DELETE FROM device_tokens WHERE id=?').bind(row.id).run();
        }
      }
    }
  }
  return { sent, skipped: false };
}
