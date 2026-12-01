#!/usr/bin/env bash
# Cloud Run へのデプロイに必要な Google Cloud のリソースを準備する。
# 手元で 1 回実行する。何度実行しても同じ結果になり、既存の Cloud Run サービスは上書きしない。
# macOS 標準の bash 3.2 でも動くように書いている。
set -euo pipefail

# 次の名前は .github/workflows/ci-deploy.yml と合わせる。
readonly AR_REPOSITORY="spring-event-sample"
readonly API_SERVICE="application-api"
readonly NOTIFICATION_SERVICE="notification-service"
readonly API_RUNTIME_SA_ID="application-api-runtime"
readonly NOTIFICATION_RUNTIME_SA_ID="notification-runtime"
readonly DEPLOYER_SA_ID="github-deployer"
readonly DEPLOY_REF="refs/heads/main"
readonly PLACEHOLDER_IMAGE="us-docker.pkg.dev/cloudrun/container/hello"
readonly ISSUER_URI="https://token.actions.githubusercontent.com"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly SCRIPT_DIR
readonly CLEANUP_POLICY_FILE="${SCRIPT_DIR}/artifact-cleanup-policy.json"

PROJECT_ID="${PROJECT_ID:-}"
REGION="${REGION:-asia-northeast1}"
GITHUB_REPO="${GITHUB_REPO:-}"
GITHUB_REPO_ID="${GITHUB_REPO_ID:-}"
GITHUB_OWNER_ID="${GITHUB_OWNER_ID:-}"
POOL_ID="${POOL_ID:-spring-event-sample-github}"
PROVIDER_ID="${PROVIDER_ID:-github-oidc}"

usage() {
  cat <<'EOF'
使い方:
  deploy/setup-gcp.sh --project-id PROJECT_ID --repo OWNER/NAME [オプション]

必須:
  --project-id ID       Google Cloud のプロジェクト ID (課金が有効であること)
  --repo OWNER/NAME     デプロイを許可する GitHub リポジトリ

任意:
  --region REGION       リージョン (既定: asia-northeast1)
  --repo-id NUMBER      リポジトリの数値 ID (省略すると GitHub の API から取得)
  --owner-id NUMBER     オーナーの数値 ID (省略すると GitHub の API から取得)
  --pool-id ID          Workload Identity プール ID (既定: spring-event-sample-github)
  --provider-id ID      Workload Identity プロバイダー ID (既定: github-oidc)

同じ値は、環境変数 PROJECT_ID, REGION, GITHUB_REPO, GITHUB_REPO_ID,
GITHUB_OWNER_ID, POOL_ID, PROVIDER_ID でも指定できます。
EOF
}

log() { printf '\n==> %s\n' "$*"; }
info() { printf '    %s\n' "$*"; }
die() {
  printf 'エラー: %s\n' "$*" >&2
  exit 1
}

# 作成直後のリソースは、反映されるまで参照に失敗することがあるため再試行する。
retry() {
  local attempt=1
  local max_attempts=6
  until "$@"; do
    if ((attempt >= max_attempts)); then
      die "${max_attempts} 回試しましたが失敗しました: $*"
    fi
    info "反映を待って再試行します (${attempt}/${max_attempts})"
    sleep $((attempt * 5))
    attempt=$((attempt + 1))
  done
}

parse_args() {
  while (($# > 0)); do
    case "$1" in
      -h | --help)
        usage
        exit 0
        ;;
      --project-id | --region | --repo | --repo-id | --owner-id | --pool-id | --provider-id)
        (($# >= 2)) || die "$1 には値が必要です"
        case "$1" in
          --project-id) PROJECT_ID="$2" ;;
          --region) REGION="$2" ;;
          --repo) GITHUB_REPO="$2" ;;
          --repo-id) GITHUB_REPO_ID="$2" ;;
          --owner-id) GITHUB_OWNER_ID="$2" ;;
          --pool-id) POOL_ID="$2" ;;
          --provider-id) PROVIDER_ID="$2" ;;
        esac
        shift 2
        ;;
      *)
        usage >&2
        die "不明な引数です: $1"
        ;;
    esac
  done

  if [[ -z "$PROJECT_ID" || -z "$GITHUB_REPO" || -z "$REGION" ]]; then
    usage >&2
    die "--project-id と --repo は必須です"
  fi
  [[ "$GITHUB_REPO" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]] ||
    die "--repo は OWNER/NAME の形式で指定してください"
}

# 名前は削除後に別の人が再利用できるため、変わらない数値 ID でリポジトリを限定する。
resolve_github_ids() {
  if [[ -z "$GITHUB_REPO_ID" || -z "$GITHUB_OWNER_ID" ]]; then
    command -v python3 >/dev/null ||
      die "python3 がありません。--repo-id と --owner-id を指定してください"
    local json ids
    if command -v gh >/dev/null && json="$(gh api "repos/${GITHUB_REPO}" 2>/dev/null)"; then
      :
    else
      command -v curl >/dev/null ||
        die "curl がありません。--repo-id と --owner-id を指定してください"
      json="$(curl --fail --silent --show-error --max-time 30 \
        "https://api.github.com/repos/${GITHUB_REPO}")" ||
        die "GitHub のリポジトリ情報を取得できません。非公開の場合は gh でログインするか、--repo-id と --owner-id を指定してください"
    fi
    ids="$(printf '%s' "$json" |
      python3 -I -c 'import json, sys; d = json.load(sys.stdin); print(d["id"], d["owner"]["id"])')" ||
      die "GitHub の応答から ID を読み取れません"
    GITHUB_REPO_ID="${ids%% *}"
    GITHUB_OWNER_ID="${ids##* }"
  fi
  [[ "$GITHUB_REPO_ID" =~ ^[0-9]+$ ]] || die "リポジトリ ID が数値ではありません"
  [[ "$GITHUB_OWNER_ID" =~ ^[0-9]+$ ]] || die "オーナー ID が数値ではありません"
}

enable_apis() {
  log "API を有効にします"
  gcloud services enable \
    run.googleapis.com \
    artifactregistry.googleapis.com \
    iam.googleapis.com \
    iamcredentials.googleapis.com \
    sts.googleapis.com \
    cloudresourcemanager.googleapis.com \
    --project "$PROJECT_ID"
}

ensure_artifact_repository() {
  log "Artifact Registry のリポジトリを準備します: ${AR_REPOSITORY}"
  if gcloud artifacts repositories describe "$AR_REPOSITORY" \
    --project "$PROJECT_ID" --location "$REGION" >/dev/null 2>&1; then
    info "作成済みです"
  else
    retry gcloud artifacts repositories create "$AR_REPOSITORY" \
      --project "$PROJECT_ID" --location "$REGION" \
      --repository-format docker \
      --description "spring-event-sample container images"
  fi
}

# イメージはコミットごとに増えて保存の費用がかかるため、古いものを自動で削除する。
# 対象はこのアプリケーションの 2 つのイメージだけで、それぞれ新しい 3 バージョンを残す。
# 実行するたびに、ファイルの内容で同じ名前のポリシーを設定し直す。
apply_cleanup_policy() {
  log "Artifact Registry のクリーンアップポリシーを設定します"
  retry gcloud artifacts repositories set-cleanup-policies "$AR_REPOSITORY" \
    --project "$PROJECT_ID" --location "$REGION" \
    --policy "$CLEANUP_POLICY_FILE" \
    --no-dry-run
}

sa_email() { printf '%s@%s.iam.gserviceaccount.com' "$1" "$PROJECT_ID"; }

ensure_service_account() {
  local id="$1" display_name="$2" email
  email="$(sa_email "$id")"
  log "サービスアカウントを準備します: ${id}"
  if gcloud iam service-accounts describe "$email" --project "$PROJECT_ID" >/dev/null 2>&1; then
    info "作成済みです"
  else
    retry gcloud iam service-accounts create "$id" \
      --project "$PROJECT_ID" --display-name "$display_name"
    retry gcloud iam service-accounts describe "$email" \
      --project "$PROJECT_ID" --format 'value(email)'
  fi
}

# デプロイ用 SA には、IAM ポリシーを変更できるロールを付けない。
grant_deployer_roles() {
  local deployer runtime_id
  deployer="serviceAccount:$(sa_email "$DEPLOYER_SA_ID")"

  log "デプロイ用サービスアカウントに権限を付けます"
  info "roles/run.developer (プロジェクト)"
  retry gcloud projects add-iam-policy-binding "$PROJECT_ID" \
    --member "$deployer" --role roles/run.developer \
    --condition None --format none

  info "roles/artifactregistry.writer (リポジトリ ${AR_REPOSITORY} のみ)"
  retry gcloud artifacts repositories add-iam-policy-binding "$AR_REPOSITORY" \
    --project "$PROJECT_ID" --location "$REGION" \
    --member "$deployer" --role roles/artifactregistry.writer --format none

  for runtime_id in "$API_RUNTIME_SA_ID" "$NOTIFICATION_RUNTIME_SA_ID"; do
    info "roles/iam.serviceAccountUser (${runtime_id} のみ)"
    retry gcloud iam service-accounts add-iam-policy-binding "$(sa_email "$runtime_id")" \
      --project "$PROJECT_ID" \
      --member "$deployer" --role roles/iam.serviceAccountUser --format none
  done
}

ensure_workload_identity_pool() {
  log "Workload Identity プールを準備します: ${POOL_ID}"
  local state
  if state="$(gcloud iam workload-identity-pools describe "$POOL_ID" \
    --project "$PROJECT_ID" --location global --format 'value(state)' 2>/dev/null)"; then
    if [[ "$state" == "DELETED" ]]; then
      info "削除済み (復元可能な状態) のため、復元します"
      retry gcloud iam workload-identity-pools undelete "$POOL_ID" \
        --project "$PROJECT_ID" --location global
    else
      info "作成済みです"
    fi
  else
    retry gcloud iam workload-identity-pools create "$POOL_ID" \
      --project "$PROJECT_ID" --location global \
      --display-name "GitHub Actions (sample)"
  fi
}

provider_command() {
  local action="$1"
  shift
  gcloud iam workload-identity-pools providers "$action" "$PROVIDER_ID" \
    --project "$PROJECT_ID" --location global \
    --workload-identity-pool "$POOL_ID" "$@"
}

ensure_workload_identity_provider() {
  log "Workload Identity プロバイダーを準備します: ${PROVIDER_ID}"
  local condition mapping state current_condition
  # このリポジトリのトークンだけを受け付ける。
  condition="assertion.repository_id == '${GITHUB_REPO_ID}' && assertion.repository_owner_id == '${GITHUB_OWNER_ID}'"
  # principalSet では属性を 1 つしか指定できないため、リポジトリ ID とブランチを結合した属性を作る。
  mapping="google.subject=assertion.sub"
  mapping+=",attribute.repository=assertion.repository"
  mapping+=",attribute.repository_id=assertion.repository_id"
  mapping+=",attribute.repository_owner_id=assertion.repository_owner_id"
  mapping+=",attribute.ref=assertion.ref"
  mapping+=",attribute.repository_id_ref=assertion.repository_id + ':' + assertion.ref"

  if state="$(provider_command describe --format 'value(state)' 2>/dev/null)"; then
    if [[ "$state" == "DELETED" ]]; then
      info "削除済み (復元可能な状態) のため、復元します"
      retry provider_command undelete
    fi
    current_condition="$(provider_command describe --format 'value(attributeCondition)')"
    if [[ "$current_condition" != "$condition" ]]; then
      die "プロバイダー ${PROVIDER_ID} は別の条件で作成されています。上書きしません。
  現在の条件: ${current_condition}
  必要な条件: ${condition}
別の --provider-id を指定するか、内容を確認してから手動で削除または更新してください。"
    fi
    info "作成済みです (属性マッピングをそろえます)"
    retry provider_command update-oidc \
      --attribute-mapping "$mapping" \
      --issuer-uri "$ISSUER_URI"
  else
    retry provider_command create-oidc \
      --display-name "GitHub OIDC" \
      --issuer-uri "$ISSUER_URI" \
      --attribute-mapping "$mapping" \
      --attribute-condition "$condition"
  fi
}

# デプロイ用 SA を借用できるのは、このリポジトリの main ブランチで実行したワークフローだけ。
grant_workload_identity_user() {
  local member
  member="principalSet://iam.googleapis.com/projects/${PROJECT_NUMBER}/locations/global/workloadIdentityPools/${POOL_ID}/attribute.repository_id_ref/${GITHUB_REPO_ID}:${DEPLOY_REF}"
  log "GitHub Actions (${DEPLOY_REF}) に、デプロイ用 SA の借用を許可します"
  retry gcloud iam service-accounts add-iam-policy-binding "$(sa_email "$DEPLOYER_SA_ID")" \
    --project "$PROJECT_ID" \
    --member "$member" --role roles/iam.workloadIdentityUser --format none
}

# サービスがなければ、仮のイメージで非公開のサービスを作る。
# 呼び出し権限を先に設定することで、デプロイ用 SA に IAM を変更する権限を持たせずに済む。
ensure_placeholder_service() {
  local service="$1" runtime_id="$2" existing
  log "Cloud Run サービスを準備します: ${service}"
  # describe の失敗を「存在しない」とみなすと、一時的なエラーで既存のサービスを上書きしうる。
  # そのため一覧で確認し、一覧の取得に失敗した場合はここで停止する。
  existing="$(gcloud run services list \
    --project "$PROJECT_ID" --region "$REGION" --format 'value(metadata.name)')"
  if printf '%s\n' "$existing" | grep -Fxq -- "$service"; then
    info "作成済みのため、変更しません"
  else
    gcloud run deploy "$service" \
      --project "$PROJECT_ID" --region "$REGION" \
      --image "$PLACEHOLDER_IMAGE" \
      --service-account "$(sa_email "$runtime_id")" \
      --no-allow-unauthenticated \
      --min-instances 0 \
      --max-instances 1 \
      --no-cpu-boost \
      --quiet
  fi
}

grant_notification_invoker() {
  log "${API_SERVICE} の SA に、${NOTIFICATION_SERVICE} の呼び出しを許可します"
  retry gcloud run services add-iam-policy-binding "$NOTIFICATION_SERVICE" \
    --project "$PROJECT_ID" --region "$REGION" \
    --member "serviceAccount:$(sa_email "$API_RUNTIME_SA_ID")" \
    --role roles/run.invoker --format none
}

print_next_steps() {
  local provider_name deployer
  provider_name="projects/${PROJECT_NUMBER}/locations/global/workloadIdentityPools/${POOL_ID}/providers/${PROVIDER_ID}"
  deployer="$(sa_email "$DEPLOYER_SA_ID")"
  cat <<EOF

準備が完了しました。権限の反映には数分かかることがあります。

GitHub の ${GITHUB_REPO} で、Settings > Secrets and variables > Actions > Variables に
次のリポジトリ変数を登録してください (Secrets ではなく Variables です)。

  GCP_PROJECT_ID                  ${PROJECT_ID}
  GCP_REGION                      ${REGION}
  GCP_WORKLOAD_IDENTITY_PROVIDER  ${provider_name}
  GCP_DEPLOYER_SERVICE_ACCOUNT    ${deployer}

gh コマンドを使う場合:

  gh variable set GCP_PROJECT_ID --repo "${GITHUB_REPO}" --body "${PROJECT_ID}"
  gh variable set GCP_REGION --repo "${GITHUB_REPO}" --body "${REGION}"
  gh variable set GCP_WORKLOAD_IDENTITY_PROVIDER --repo "${GITHUB_REPO}" --body "${provider_name}"
  gh variable set GCP_DEPLOYER_SERVICE_ACCOUNT --repo "${GITHUB_REPO}" --body "${deployer}"

登録後、main に push するか、Actions タブから "CI and deploy" を main で手動実行します。
詳しくは docs/deploy.md を参照してください。
EOF
}

main() {
  parse_args "$@"
  command -v gcloud >/dev/null || die "gcloud がありません"
  [[ -f "$CLEANUP_POLICY_FILE" ]] || die "ファイルがありません: ${CLEANUP_POLICY_FILE}"
  resolve_github_ids

  log "設定内容"
  info "プロジェクト: ${PROJECT_ID}"
  info "リージョン: ${REGION}"
  info "GitHub: ${GITHUB_REPO} (repository_id=${GITHUB_REPO_ID}, owner_id=${GITHUB_OWNER_ID})"

  enable_apis
  PROJECT_NUMBER="$(gcloud projects describe "$PROJECT_ID" --format 'value(projectNumber)')"
  [[ "$PROJECT_NUMBER" =~ ^[0-9]+$ ]] || die "プロジェクト番号を取得できません"

  ensure_artifact_repository
  apply_cleanup_policy
  ensure_service_account "$API_RUNTIME_SA_ID" "application-api runtime"
  ensure_service_account "$NOTIFICATION_RUNTIME_SA_ID" "notification-service runtime"
  ensure_service_account "$DEPLOYER_SA_ID" "GitHub Actions deployer"
  grant_deployer_roles

  ensure_workload_identity_pool
  ensure_workload_identity_provider
  grant_workload_identity_user

  ensure_placeholder_service "$NOTIFICATION_SERVICE" "$NOTIFICATION_RUNTIME_SA_ID"
  ensure_placeholder_service "$API_SERVICE" "$API_RUNTIME_SA_ID"
  grant_notification_invoker

  print_next_steps
}

main "$@"
