import { openAsBlob } from "node:fs";
import { JWT } from "google-auth-library";

const api = "https://androidpublisher.googleapis.com";
const packageName = "com.trevisolli.unusualstickers";
const scope = "https://www.googleapis.com/auth/androidpublisher";
const track = "production";

async function playAccessToken(serviceAccountJson) {
  if (!serviceAccountJson) {
    throw new Error("Configure GOOGLE_PLAY_SERVICE_ACCOUNT_JSON no ambiente google-play.");
  }
  try {
    const { client_email: email, private_key: key } = JSON.parse(serviceAccountJson);
    if (!email || !key) throw new Error("Credencial incompleta.");
    const { token } = await new JWT({ email, key, scopes: [scope] }).getAccessToken();
    if (!token) throw new Error("Token indisponível.");
    return token;
  } catch {
    throw new Error("Falha na autenticação da conta de serviço da Google Play. Confira a credencial do ambiente.");
  }
}

function playRequest(token) {
  return async (path, { method = "GET", json, bundle } = {}) => {
    const headers = { Authorization: `Bearer ${token}` };
    if (json !== undefined) headers["Content-Type"] = "application/json";
    const body = bundle ?? (json === undefined ? undefined : JSON.stringify(json));
    const response = await fetch(api + path, {
      method,
      headers,
      body,
      signal: AbortSignal.timeout(bundle ? 180_000 : 30_000),
    });
    const data = await response.json().catch(() => null);
    if (!response.ok) {
      const detail = data?.error?.message || response.statusText;
      throw new Error(`Google Play retornou HTTP ${response.status}: ${detail.replace(/\\s+/g, " ")}`);
    }
    return data;
  };
}

export async function publishBundle({ request, versionCode, releaseName, bundle }) {
  if (!Number.isSafeInteger(versionCode) || versionCode < 1) {
    throw new Error("versionCode inválido para a Google Play.");
  }
  const editsPath = `/androidpublisher/v3/applications/${packageName}/edits`;
  const edit = await request(editsPath, { method: "POST", json: {} });
  if (!edit?.id) throw new Error("A Google Play não retornou o ID da edição.");

  const editPath = `${editsPath}/${encodeURIComponent(edit.id)}`;
  const trackPath = `${editPath}/tracks/${track}`;
  let committed = false;
  try {
    const current = await request(trackPath);
    if (current?.track !== track) throw new Error("A Google Play não retornou a faixa de produção.");
    const releases = current.releases ?? [];
    if (releases.some((release) => release.status === "completed" && release.versionCodes?.includes(String(versionCode)))) {
      return "already-submitted";
    }
    if (releases.some((release) => release.versionCodes?.some((code) => Number(code) > versionCode))) {
      throw new Error(`Já existe uma versão mais nova na faixa ${track}.`);
    }
    if (releases.some((release) => release.status !== "completed")) {
      throw new Error(`A faixa ${track} tem uma release em rascunho ou rollout. Resolva-a no Play Console antes de reenviar.`);
    }

    const uploaded = await request(`/upload${editPath}/bundles?uploadType=media`, { method: "POST", bundle });
    if (uploaded?.versionCode !== versionCode) {
      throw new Error("O versionCode do AAB diverge da release aprovada.");
    }
    await request(trackPath, {
      method: "PUT",
      json: { track, releases: [{ name: releaseName, versionCodes: [String(versionCode)], status: "completed" }] },
    });
    // Uma nova release nunca deve cancelar outra que já está em análise.
    await request(`${editPath}:commit?changesNotSentForReview=false&changesInReviewBehavior=ERROR_IF_IN_REVIEW`, {
      method: "POST",
    });
    committed = true;
    return "submitted";
  } finally {
    if (!committed) {
      await request(editPath, { method: "DELETE" }).catch(() => {
        console.warn("Não foi possível descartar a edição na Google Play. Ela expira automaticamente.");
      });
    }
  }
}

async function main() {
  const [bundlePath, releaseName, code] = process.argv.slice(2);
  if (!bundlePath || !releaseName || !code) {
    throw new Error("Informe o AAB, a tag da release e o versionCode.");
  }
  const bundle = await openAsBlob(bundlePath, { type: "application/octet-stream" });
  const token = await playAccessToken(process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON);
  const result = await publishBundle({ request: playRequest(token), versionCode: Number(code), releaseName, bundle });
  console.log(result === "submitted"
    ? `${releaseName} enviada à Google Play na faixa ${track}.`
    : `${releaseName} já consta na faixa ${track} da Google Play.`);
}

if (import.meta.main) {
  main().catch((error) => {
    console.error(error.message);
    process.exitCode = 1;
  });
}
