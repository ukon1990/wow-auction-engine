# Deployment

This repository supports two production deployment paths:

- **AWS EC2** (legacy): one instance per region, Docker on EC2, SSM restarts
- **VPS Kubernetes** (current): a single Kubernetes cluster on a VPS hosts the app at `tw.jonaskf.net` (`ee.jonaskf.net` stays as an alias host)

EC2 app rollouts are disabled while `instance_enabled` is `"false"` in `infra/regions.json`. CloudFormation stacks can still be maintained for auth and shared AWS resources.

## Layout

- `infra/regions.json`: enabled regions and per-region overrides
- `infra/cloudformation/app-region.yaml`: reusable per-region CloudFormation stack
- `infra/kubernetes/vps/`: Kubernetes manifests for the VPS deployment
- `scripts/deploy/sync-ssm-parameters.sh`: writes runtime configuration to SSM Parameter Store
- `scripts/deploy/restart-container.sh`: restarts backend and frontend containers on the EC2 instance through SSM
- `scripts/deploy/deploy-vps-local.sh`: local VPS deploy script (build, push to GHCR, kubectl apply)
- `.github/workflows/ci.yml`: verifies backend/frontend changes and uploads deployable artifacts on `master`
- `.github/workflows/deploy-production.yml`: orchestrates EC2 production deployment from `master`
- `.github/workflows/deploy-vps.yml`: orchestrates VPS Kubernetes deployment from `master`
- `.github/workflows/reusable-build-image.yml`: builds backend or frontend runtime images from deployable artifacts
  - The backend image downloads the DB-IP Lite country database at build time (needs outbound HTTPS to
    `download.db-ip.com`; without it the image still builds, logs a warning and records no countries).
- `.github/workflows/reusable-deploy-region.yml`: deploys one EC2 region at a time

## What Happens On Push To `master`

1. `App PR Checks` always starts with a lightweight change-classification job.
2. If the commit changed backend-relevant files, the backend verify job runs Maven `verify` and, on `master`, uploads:
   - coverage artifacts
   - the deployable `.war` artifact
3. If the commit changed frontend-relevant files, the frontend job runs Prettier, ESLint, tests, and production build, then uploads the compressed build artifact on `master`.
4. If the commit only changed clearly irrelevant files, expensive verify jobs are skipped and the workflow still completes successfully.
5. If `App PR Checks` finishes successfully on `master`, `Deploy Production` starts with the same conservative change classifier.
5. The deploy workflow reads enabled regions from `infra/regions.json` only when deployment-relevant files changed.
6. For each enabled region, sequentially:
   - app-only changes:
     - push changed service Docker images to their regional ECR repositories
     - restart the EC2-hosted backend and/or frontend container through SSM
     - verify `/api/health` for backend rollout and `/` for frontend rollout
   - infra-affecting changes:
     - sync runtime env vars into SSM Parameter Store
     - run `aws cloudformation deploy`
     - push service Docker images to regional ECR repositories
     - restart both EC2-hosted containers through SSM
     - verify `/api/health` and `/`

The expensive jobs therefore show as `skipped` when a change is clearly irrelevant, and CloudFormation only runs when the stack or deploy contract changed.

The SSR server trusts `TRUST_PROXY_HOPS` proxy hops (default `1`: ALB or ingress) for the client address. The EC2 stack output `TrustProxyHops` is `0` without the load balancer; the deploy workflow and `local-production-frontend.sh` pass it on SSM restarts (not through UserData), so after an instance reboot the systemd unit starts the frontend with the default `1` until the next deploy restarts it; redeploy a stack without the load balancer after a reboot. Per-client limits in the backend depend on it being right.

## Health Check Contract

The deploy workflow verifies backend rollout with `GET /api/health` through the frontend proxy and frontend rollout with `GET /`.

Current `/api/health` behavior:

- `204 No Content`: the app is running and no scheduled update batch appears stalled
- `503 Service Unavailable`: the app is alive but believes an update batch has stopped making progress longer than the configured threshold

This is intentional. A region should fail deployment verification not only when the process is down, but also when it is stuck in a hung state such as:

- GC or heap pressure
- CPU saturation during large auction processing
- blocked S3, Blizzard API, or database work

The default stalled-update threshold is `PT20M` from application config.

## Change Classification

The shared classifier lives in `scripts/deploy/classify_changes.py`.

It conservatively enables work when files could affect:

- backend verification:
  - `backend/src/**`
  - `backend/pom.xml`
  - `backend/mvnw`
  - `backend/mvnw.cmd`
  - `backend/.mvn/**`
  - `backend/Dockerfile`
  - backend CI workflow inputs such as `.github/actions/**`
- app rollout:
  - runtime/build-affecting code and resources
  - `backend/Dockerfile`
  - deploy workflows
  - `.github/actions/**`
  - `scripts/deploy/**`
  - `infra/regions.json`
- CloudFormation:
  - `infra/cloudformation/**`
  - `infra/regions.json`
  - deploy workflows and shared deploy actions
  - deploy scripts that can affect stack/bootstrap assumptions

When in doubt, the classifier runs the relevant work instead of skipping it.

## Manual Infra Sync

The repository also includes `.github/workflows/manual-infra-sync.yml`.

Use it when you want to force CloudFormation without relying on changed-file detection. It supports:

- a target `ref`
- one region or `all`
- an option to skip the app rollout and perform infra-only sync

## VPS Kubernetes Deployment

Production app traffic is served from a VPS Kubernetes cluster at `https://tw.jonaskf.net` (alias `https://ee.jonaskf.net`, same Ingress and certificate; Kubernetes namespace and resources keep the `ee` name).

### What Happens On Push To `master` (VPS)

1. `App PR Checks` finishes successfully on `master`.
2. `Deploy VPS` starts and classifies changed files.
3. When app rollout is required, it builds `linux/amd64` images, pushes them to GHCR, applies manifests under `infra/kubernetes/vps/`, updates the backend image and waits for it before updating the frontend (the backend uses `Recreate`: the single node has no room for a surge pod), and verifies `/` and `/api/health`.

EC2 `Deploy Production` still runs for auth/infra work, but app rollouts to EC2 are skipped while every region has `instance_enabled: "false"`.

### VPS Cluster Prerequisites

The manifests assume the cluster already provides:

- Traefik as the ingress controller (`ingressClassName: traefik`)
- cert-manager with a `letsencrypt-http01` cluster issuer for TLS
- Traefik passing the real client IP (for example its service with `externalTrafficPolicy: Local`); otherwise all anonymous visitors share one dashboards rate-limit bucket. The frontend sets `TRUST_PROXY_HOPS: "1"`; use `2` if a CDN is in front.

The VPS backend runs as a single deployment handling all Blizzard regions (`Europe`, `NorthAmerica`, `Korea`, `Taiwan`).

### Local VPS Deploy

Use `scripts/deploy/deploy-vps-local.sh` when you already have `kubectl` access to the cluster. It reads kubeconfig from the `KUBECONFIG` environment variable (the same file `kubectl` uses on your machine).

Example:

```bash
export KUBECONFIG="$HOME/.kube/config"
export GHCR_IMAGE_PREFIX="ghcr.io/<owner>/wow-auction-engine"
export GHCR_PULL_TOKEN="<github-token-with-read:packages>"
# plus BLIZZARD_*, DB_*, and WAE_AUTH_SESSION_SECRET

bash scripts/deploy/deploy-vps-local.sh
```

### VPS GitHub Secrets

Add these to the `production` GitHub Environment:

- `KUBECONFIG_B64`: base64-encoded kubeconfig for the VPS cluster
- `PROD_GHCR_PULL_TOKEN`: GitHub token that can pull (and push, for CI) images from GHCR

The workflow also reuses the existing production secrets (`PROD_BLIZZARD_*`, `PROD_AUCTION_ENGINE_DB_*`, `PROD_AUTH_SESSION_SECRET`, optional Cognito/AWS overrides).

#### Creating `KUBECONFIG_B64`

GitHub Actions runners do not have your local kubeconfig. Locally, `kubectl` works because it reads `~/.kube/config` (or whatever `KUBECONFIG` points to). For CI, copy that same file into a secret:

```bash
# macOS / Linux — use the kubeconfig that already works for you:
base64 < "${KUBECONFIG:-$HOME/.kube/config}" | tr -d '\n'
```

Paste the single-line output into a GitHub Environment secret named `KUBECONFIG_B64` under **Settings → Environments → production → Secrets**.

To verify before saving:

```bash
printf '%s' "$KUBECONFIG_B64" | base64 -d > /tmp/ci-kubeconfig
KUBECONFIG=/tmp/ci-kubeconfig kubectl cluster-info
```

#### Creating `PROD_GHCR_PULL_TOKEN`

Create a fine-grained or classic GitHub personal access token with `read:packages` (and `write:packages` if CI should push images). The cluster uses this token for the `ghcr` image pull secret; the workflow uses it to push images during deploy.

## GitHub Setup

### Required GitHub Secrets

Repository or environment secrets:

- `AWS_DEPLOY_ROLE_ARN`
- `PROD_BLIZZARD_CLIENT_ID`
- `PROD_BLIZZARD_CLIENT_SECRET`
- `PROD_AUCTION_ENGINE_DB_URL`
- `PROD_AUCTION_ENGINE_DB_USERNAME`
- `PROD_AUCTION_ENGINE_DB_PASSWORD`

### Optional GitHub Variables

Set these as repository variables, or commit the values in `infra/regions.json`, after you have a Route53-managed production domain:

- `PROD_ROOT_DOMAIN_NAME`: the Route53 root domain, for example `example.com`
- `PROD_HOSTED_ZONE_ID`: the Route53 hosted zone ID for that root domain

If both values are blank, deployment uses direct regional public IPs and the Cognito Hosted UI is configured only for localhost callback URLs.

Optional secrets:

- `PROD_AWS_ACCESS_KEY`
- `PROD_AWS_SECRET_KEY`
- `PROD_WAE_DYNAMODB_ENDPOINT`
- `PROD_WAE_S3_ENDPOINT`
- `PROD_JAVA_TOOL_OPTIONS`
- `PROD_GHCR_PULL_TOKEN` (required for VPS deploy; cluster image pulls and CI GHCR push)
- `KUBECONFIG_B64` (required for VPS deploy; see [VPS Kubernetes Deployment](#vps-kubernetes-deployment))

Notes:

- `AWS_DEPLOY_ROLE_ARN` is the IAM role assumed by GitHub Actions through OIDC
- `PROD_AWS_ACCESS_KEY` and `PROD_AWS_SECRET_KEY` are optional; the running application can use the EC2 instance role instead
- the deploy job uses the GitHub Environment `production`
- the deploy role is separate from the EC2 instance role created by CloudFormation

### Desktop app releases

`.github/workflows/desktop.yml` publishes installers and the signed update manifest to `releases/desktop/` when a
`desktop-v<x.y.z>` tag is pushed; the addon repository publishes the addon suite to `releases/addons/` the same
way. Both prefixes, and `addon-data/` (market and community files), must be public-read in the bucket the app reads
(`wah-data-eu` for releases), like `media/`: `bun run infra:s3-public-read` prints the merged policies (only the
statement `TradewrightDesktopPublicRead` is added or replaced, other statements stay), `-- --apply` writes them with
your AWS credentials.

- Two Ed25519 signing keys, one per feed, so neither repository holds the other's key: generate each pair with
  `bun run desktop:release-key:app` / `desktop:release-key:addons` (`desktop/scripts/release-key.sh`) (both public keys are built into the app; without a private key
  nothing is published for that feed).
- Each private key is an **environment** secret, never a repository secret: `APP_RELEASE_SIGNING_KEY` in this
  repository's environment `desktop-release`, `ADDON_RELEASE_SIGNING_KEY` in the addon repository's environment
  `addon-release`. Both environments need required reviewers and deployment branch/tag rules that allow only the
  release tags (`desktop-v*` here), plus a tag protection rule for those tags; the publish jobs run in them.
- Secrets: `AWS_ACCESS_KEY_ID` and
  `AWS_SECRET_ACCESS_KEY` of an IAM user that may only write `releases/*` in that bucket (static keys, unlike the
  OIDC deploy role), variable `DESKTOP_RELEASE_BUCKET`.
- Optional signing: `WINDOWS_CERT_PFX_BASE64`, `WINDOWS_CERT_PASSWORD`; `MACOS_CERT_P12_BASE64`,
  `MACOS_CERT_PASSWORD`, `MACOS_SIGNING_IDENTITY`, `MACOS_NOTARY_APPLE_ID`, `MACOS_NOTARY_PASSWORD`,
  `MACOS_NOTARY_TEAM_ID`. Without them the installers are unsigned (SmartScreen and Gatekeeper warnings).

### Recommended GitHub Environment

Create a GitHub Environment named `production` if you want:

- environment-scoped secrets
- manual approvals
- deployment visibility in GitHub UI

## AWS Setup

### Manual AWS Setup Checklist

1. Create the GitHub OIDC provider in IAM.
2. Create the GitHub deploy role.
3. Add the trust policy shown below to that role.
4. Add the permissions policy shown below to that role.
5. Copy the role ARN into the GitHub secret `AWS_DEPLOY_ROLE_ARN`.
6. Make sure the target regions are enabled in your AWS account.
7. Make sure the account has a default VPC and subnet in each target region, or extend the workflow/template to pass explicit `VpcId` and `SubnetId`.
8. Add the required GitHub repository/environment secrets.
9. Make sure the external MariaDB instance accepts traffic from the deployed EC2 instances.
10. Make sure the DynamoDB tables and S3 buckets expected by the app already exist.

### 1. Create the GitHub OIDC Provider

In AWS IAM, create an OpenID Connect provider if one does not already exist:

- Provider URL: `https://token.actions.githubusercontent.com`
- Audience: `sts.amazonaws.com`

### 2. Create the Deploy Role Trust Policy

Create an IAM role for GitHub Actions. This is the role whose ARN goes into `AWS_DEPLOY_ROLE_ARN`.

Use this trust policy, replacing:

- `<ACCOUNT_ID>` with your 12-digit AWS account ID
- `<OWNER>` with your GitHub username or organization
- `<REPO>` with your repository name

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Principal": {
        "Federated": "arn:aws:iam::<ACCOUNT_ID>:oidc-provider/token.actions.githubusercontent.com"
      },
      "Action": "sts:AssumeRoleWithWebIdentity",
      "Condition": {
        "StringEquals": {
          "token.actions.githubusercontent.com:aud": "sts.amazonaws.com"
        },
        "StringLike": {
          "token.actions.githubusercontent.com:sub": [
            "repo:<OWNER>/<REPO>:environment:production",
            "repo:<OWNER>/<REPO>:ref:refs/heads/master"
          ]
        }
      }
    }
  ]
}
```

Common mistake:

- the `sub` string must match exactly
- accidental spaces in `repo:<OWNER>/<REPO>:...` will break OIDC authentication

### 3. Deploy Role Permissions Policy

Attach this full permissions policy to the GitHub deploy role:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Sid": "CloudFormationDeploy",
      "Effect": "Allow",
      "Action": [
        "cloudformation:CreateStack",
        "cloudformation:UpdateStack",
        "cloudformation:DeleteStack",
        "cloudformation:DescribeStacks",
        "cloudformation:DescribeStackEvents",
        "cloudformation:DescribeStackResources",
        "cloudformation:GetTemplateSummary",
        "cloudformation:ValidateTemplate",
        "cloudformation:CreateChangeSet",
        "cloudformation:DescribeChangeSet",
        "cloudformation:ExecuteChangeSet",
        "cloudformation:DeleteChangeSet",
        "cloudformation:ContinueUpdateRollback"
      ],
      "Resource": "*"
    },
    {
      "Sid": "IamForStackResources",
      "Effect": "Allow",
      "Action": [
        "iam:CreateRole",
        "iam:DeleteRole",
        "iam:GetRole",
        "iam:PassRole",
        "iam:AttachRolePolicy",
        "iam:DetachRolePolicy",
        "iam:PutRolePolicy",
        "iam:DeleteRolePolicy",
        "iam:CreateInstanceProfile",
        "iam:DeleteInstanceProfile",
        "iam:GetInstanceProfile",
        "iam:AddRoleToInstanceProfile",
        "iam:RemoveRoleFromInstanceProfile",
        "iam:TagRole"
      ],
      "Resource": "*"
    },
    {
      "Sid": "Ec2Infrastructure",
      "Effect": "Allow",
      "Action": [
        "ec2:RunInstances",
        "ec2:TerminateInstances",
        "ec2:StartInstances",
        "ec2:StopInstances",
        "ec2:ModifyInstanceAttribute",
        "ec2:DescribeInstances",
        "ec2:DescribeImages",
        "ec2:DescribeSecurityGroups",
        "ec2:DescribeVolumes",
        "ec2:CreateSecurityGroup",
        "ec2:DeleteSecurityGroup",
        "ec2:AuthorizeSecurityGroupIngress",
        "ec2:RevokeSecurityGroupIngress",
        "ec2:AuthorizeSecurityGroupEgress",
        "ec2:RevokeSecurityGroupEgress",
        "ec2:CreateTags",
        "ec2:DescribeTags",
        "ec2:AllocateAddress",
        "ec2:AssociateAddress",
        "ec2:DisassociateAddress",
        "ec2:ReleaseAddress",
        "ec2:DescribeAddresses",
        "ec2:DescribeVpcs",
        "ec2:DescribeSubnets"
      ],
      "Resource": "*"
    },
    {
      "Sid": "HttpsAndDnsInfrastructure",
      "Effect": "Allow",
      "Action": [
        "acm:RequestCertificate",
        "acm:DescribeCertificate",
        "acm:DeleteCertificate",
        "acm:AddTagsToCertificate",
        "elasticloadbalancing:CreateLoadBalancer",
        "elasticloadbalancing:DeleteLoadBalancer",
        "elasticloadbalancing:DescribeLoadBalancers",
        "elasticloadbalancing:CreateTargetGroup",
        "elasticloadbalancing:DeleteTargetGroup",
        "elasticloadbalancing:DescribeTargetGroups",
        "elasticloadbalancing:CreateListener",
        "elasticloadbalancing:DeleteListener",
        "elasticloadbalancing:DescribeListeners",
        "elasticloadbalancing:ModifyListener",
        "elasticloadbalancing:ModifyTargetGroup",
        "elasticloadbalancing:RegisterTargets",
        "elasticloadbalancing:DeregisterTargets",
        "elasticloadbalancing:AddTags",
        "elasticloadbalancing:RemoveTags",
        "route53:ChangeResourceRecordSets",
        "route53:GetChange",
        "route53:GetHostedZone",
        "route53:ListHostedZones"
      ],
      "Resource": "*"
    },
    {
      "Sid": "CognitoAuthStack",
      "Effect": "Allow",
      "Action": [
        "cognito-idp:CreateUserPool",
        "cognito-idp:DeleteUserPool",
        "cognito-idp:DescribeUserPool",
        "cognito-idp:UpdateUserPool",
        "cognito-idp:CreateUserPoolClient",
        "cognito-idp:DeleteUserPoolClient",
        "cognito-idp:DescribeUserPoolClient",
        "cognito-idp:UpdateUserPoolClient",
        "cognito-idp:CreateUserPoolDomain",
        "cognito-idp:DeleteUserPoolDomain",
        "cognito-idp:DescribeUserPoolDomain",
        "cognito-idp:TagResource",
        "cognito-idp:UntagResource"
      ],
      "Resource": "*"
    },
    {
      "Sid": "EcrRepositoriesAndImages",
      "Effect": "Allow",
      "Action": [
        "ecr:GetAuthorizationToken",
        "ecr:CreateRepository",
        "ecr:DescribeRepositories",
        "ecr:TagResource",
        "ecr:DeleteRepository",
        "ecr:PutImage",
        "ecr:InitiateLayerUpload",
        "ecr:UploadLayerPart",
        "ecr:CompleteLayerUpload",
        "ecr:BatchCheckLayerAvailability",
        "ecr:BatchGetImage"
      ],
      "Resource": "*"
    },
    {
      "Sid": "SsmDeployment",
      "Effect": "Allow",
      "Action": [
        "ssm:GetParameter",
        "ssm:GetParameters",
        "ssm:PutParameter",
        "ssm:SendCommand",
        "ssm:ListCommandInvocations",
        "ssm:DescribeInstanceInformation"
      ],
      "Resource": "*"
    },
    {
      "Sid": "CloudWatchLogs",
      "Effect": "Allow",
      "Action": [
        "logs:CreateLogGroup",
        "logs:DeleteLogGroup",
        "logs:PutRetentionPolicy",
        "logs:TagResource",
        "logs:ListTagsForResource",
        "logs:DescribeLogGroups"
      ],
      "Resource": "*"
    }
  ]
}
```

The deploy workflow uses OIDC. It does not require long-lived AWS access keys.

### 4. Verify Target Regions

Make sure the AWS account can deploy into the regions listed in `infra/regions.json`, for example:

- `eu-north-1`
- `us-east-1`
- `ap-northeast-2`

Also verify that your account has quota and access for:

- `t4g.micro`
- Elastic IPs
- ECR
- SSM
- CloudFormation

### 5. Verify Existing Application Dependencies

This repository does not provision the MariaDB database. If you use an external database, make sure it accepts connections from the deployed EC2 instances.

If the application uses production S3 buckets or DynamoDB tables, make sure:

- those resources exist
- the EC2 instance role created by CloudFormation is allowed to access them

The current code expects at least:

- DynamoDB table `wah_auction_houses`
- DynamoDB table `wah_auction_houses_update_log`
- S3 buckets matching `wah-data*`

Public prefixes in those buckets are read anonymously, so their bucket policy must allow public `s3:GetObject`
(managed outside this repository):

- `media/`: item and NPC pictures shown on the site
- `addon-data/`: the market and community files the desktop app downloads for the `Tradewright_Data` addon
  ([`docs/addon-data-export.md`](../docs/addon-data-export.md)); add it next to `media/` before the app ships

## Runtime Configuration

The runtime configuration is written to SSM under:

`/<app-name>/<environment>/<aws-region>/...`

Example:

`/wow-auction-engine/prod/eu-north-1/BLIZZARD_CLIENT_ID`

Important keys include:

- `SPRING_PROFILES_ACTIVE`
- `WAE_AWS_REGION`
- `WAE_BLIZZARD_REGIONS`
- `WAE_BLIZZARD_REGION` (compatibility fallback)
- `AUCTION_ENGINE_DB_URL`
- `AUCTION_ENGINE_DB_USERNAME`
- `AUCTION_ENGINE_DB_PASSWORD`
- `BLIZZARD_CLIENT_ID`
- `BLIZZARD_CLIENT_SECRET`
- `JVM_MAX_RAM_PERCENTAGE`
- `JAVA_TOOL_OPTIONS`
- optional endpoint overrides for S3 and DynamoDB

Recommended production diagnostics for incident-prone regions:

- `JAVA_TOOL_OPTIONS=-Xlog:gc*:stdout:time,level,tags -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/tmp`

This enables GC logging to CloudWatch and writes a heap dump on OOM to local disk.

## Incident Commands

Use these commands from your local machine when a regional instance looks unhealthy.

### 1. Resolve the regional instance ID

Example for Europe:

```bash
aws cloudformation describe-stacks \
  --region eu-north-1 \
  --stack-name wah-wow-auction-engine-prod-eu-north-1 \
  --query "Stacks[0].Outputs[?OutputKey=='AppInstanceId'].OutputValue" \
  --output text
```

Example for North America:

```bash
aws cloudformation describe-stacks \
  --region us-west-1 \
  --stack-name wah-wow-auction-engine-prod-us-west-1 \
  --query "Stacks[0].Outputs[?OutputKey=='AppInstanceId'].OutputValue" \
  --output text
```

### 2. Run the container inspection script through SSM

This uses [`scripts/deploy/inspect-container-state.sh`](../scripts/deploy/inspect-container-state.sh) on the EC2 host and prints:

- `docker ps`
- `docker stats --no-stream`
- container state and restart count
- Java RSS and CPU
- cgroup memory and CPU data
- recent container logs
- kernel OOM hints
- the runtime env keys loaded into the container

Example:

```bash
aws ssm send-command \
  --region eu-north-1 \
  --instance-ids <instance-id> \
  --document-name AWS-RunShellScript \
  --comment "Inspect wow-auction-engine" \
  --parameters commands='["APP_NAME=wow-auction-engine ENV_FILE_PATH=/opt/wow-auction-engine/config/app.env /opt/wow-auction-engine/bin/inspect-container-state.sh"]' \
  --query 'Command.CommandId' \
  --output text
```

Then fetch the output:

```bash
aws ssm list-command-invocations \
  --region eu-north-1 \
  --command-id <command-id> \
  --details
```

If the command remains `Delayed` or `Undeliverable`, treat that as a sign the host may still be overloaded or the SSM agent is not making progress.

### 3. Read recent application logs

Recent logs from the regional log group:

```bash
aws logs tail /aws/ec2/wow-auction-engine/prod/eu-north-1 --since 30m
```

Follow logs live:

```bash
aws logs tail /aws/ec2/wow-auction-engine/prod/eu-north-1 --follow
```

Look for:

- long gaps in output
- repeated auction processing starts without matching completion logs
- GC logs from `JAVA_TOOL_OPTIONS`
- OOM, DB timeout, or S3/Blizzard download failures

### 4. Check the public health endpoint

First resolve the current base URL from the stack output:

```bash
aws cloudformation describe-stacks \
  --region eu-north-1 \
  --stack-name wah-wow-auction-engine-prod-eu-north-1 \
  --query "Stacks[0].Outputs[?OutputKey=='AppBaseUrl'].OutputValue" \
  --output text
```

Then call `/api/health` on that URL:

```bash
curl -i "$(aws cloudformation describe-stacks \
  --region eu-north-1 \
  --stack-name wah-wow-auction-engine-prod-eu-north-1 \
  --query "Stacks[0].Outputs[?OutputKey=='AppBaseUrl'].OutputValue" \
  --output text)/api/health"
```

Interpretation:

- `204`: region is considered healthy
- `503`: the app believes an update batch is stalled; inspect application logs for the detailed reason
- timeout: the JVM or web stack is overloaded badly enough that even the health handler is not responding in time

### 5. Restart only the application container

Use this when the host is reachable and SSM is still responsive.

```bash
aws ssm send-command \
  --region eu-north-1 \
  --instance-ids <instance-id> \
  --document-name AWS-RunShellScript \
  --comment "Restart wow-auction-engine" \
  --parameters commands='["sudo systemctl restart wow-auction-engine.service"]'
```

### 6. Reboot or stop/start the EC2 instance

Use this when the container is unresponsive and SSM or Docker commands are not making progress.

Reboot:

```bash
aws ec2 reboot-instances --region eu-north-1 --instance-ids <instance-id>
```

Full stop/start:

```bash
aws ec2 stop-instances --region eu-north-1 --instance-ids <instance-id>
aws ec2 start-instances --region eu-north-1 --instance-ids <instance-id>
```

Because the stack uses an Elastic IP and systemd bootstraps the container on startup, a stop/start should bring the same public endpoint back.

## Scaling Regions Up Or Down

To add, remove, or disable a region:

1. update `infra/regions.json`
2. commit the change
3. push to `master`

The deploy workflow will only act on regions marked as enabled in that file.

Typical changes:

- change `instance_type` to scale vertically
- change `enabled` to include or exclude a region
- adjust `allowed_ingress_cidr`
- adjust JVM settings per region
- adjust runtime diagnostics passed through `JAVA_TOOL_OPTIONS`

## Production Region Layout

The deploy contract now distinguishes the AWS deployment region from the Blizzard regions handled by that instance.

- `eu-north-1` deploys the Europe stack with `blizzard_regions: ["Europe"]`
- `us-west-1` deploys the North America stack with `blizzard_regions: ["NorthAmerica"]`
- `ap-northeast-2` deploys the Asia stack with `blizzard_regions: ["Korea", "Taiwan"]`

The Asia stack is intentionally a single Seoul deployment that updates both Korea and Taiwan auction houses.

## regions.json Contract

Each enabled entry in [`infra/regions.json`](C:/Users/jonas/.codex/worktrees/173c/wow-auction-engine/infra/regions.json) should declare:

- `aws_region`
- `blizzard_regions`
- `instance_type`
- `allowed_ingress_cidr`
- `jvm_max_ram_percentage`
- `container_port`
- `health_check_path`
- `instance_enabled`
- `stack_name`

`blizzard_regions` is an array in source control and is written to runtime as `WAE_BLIZZARD_REGIONS` using comma-separated values.

## First-Deploy Caveats

- The current stack is intentionally small and EC2-focused
- it does not create a full VPC layout
- the workflow currently looks up the default VPC and one default subnet in the target region and passes them into CloudFormation
- if your AWS account does not have a default VPC in that region, the deploy will fail and the template/workflow must be extended to pass explicit `VpcId` and `SubnetId`

## Troubleshooting

### OIDC Fails With `Not authorized to perform sts:AssumeRoleWithWebIdentity`

Usually caused by one of:

- wrong `AWS_DEPLOY_ROLE_ARN`
- wrong trust relationship on the deploy role
- `sub` condition does not match the repo, branch, or environment
- GitHub OIDC provider created in the wrong AWS account

Start by verifying the trust policy matches the exact GitHub repo and the `production` environment.

### CloudFormation Fails With `ROLLBACK_COMPLETE`

CloudFormation cannot update a stack in `ROLLBACK_COMPLETE`.

The deploy workflow deletes rollback-only stacks automatically before retrying create/update.

### CloudFormation Fails With `UPDATE_ROLLBACK_FAILED`

CloudFormation cannot update a stack in `UPDATE_ROLLBACK_FAILED`.

The deploy workflow attempts to recover this automatically with `ContinueUpdateRollback` before retrying the deploy.

If the stack is still stuck, run:

```bash
aws cloudformation continue-update-rollback \
  --region <aws-region> \
  --stack-name <stack-name>
```

If the rollback remains stuck because of an earlier bad EC2 instance update, ensure the deploy role still has:

- `ec2:StopInstances`
- `ec2:StartInstances`
- `ec2:ModifyInstanceAttribute`
- `ec2:DescribeVolumes`

### CloudFormation Fails Resolving The Amazon Linux AMI

If you see an error mentioning:

`not authorized to perform: ssm:GetParameters on resource: arn:aws:ssm:...:parameter/aws/service/ami-amazon-linux-latest/...`

the deploy role is missing SSM read access for AWS-managed public parameters. The template resolves the latest Amazon Linux 2023 ARM64 AMI through a public SSM parameter.

### CloudFormation Fails Creating `AppSecurityGroup`

If you see an error like:

`SecurityGroupEgress cannot be specified without VpcId`

it means the stack was missing VPC context. The workflow now resolves the default VPC and a subnet automatically. If your AWS account has no default VPC in that region, you must either create one or extend the workflow/template to pass explicit `VpcId` and `SubnetId`.

### CloudFormation Fails Creating `AppRepository`

If you see an error mentioning:

`not authorized to perform: ecr:TagResource`

the GitHub deploy role is missing ECR tagging permissions.

If rollback later fails with:

`not authorized to perform: ecr:DeleteRepository`

the deploy role is missing ECR repository deletion permissions needed for CloudFormation rollback.

### CloudFormation Fails Creating `AppInstanceRole`

If you see an error mentioning:

`Access denied for operation 'logs:DescribeLogGroups'`

the GitHub deploy role is missing CloudWatch Logs describe permissions needed while CloudFormation evaluates the log group reference in the IAM policy.

### CloudFormation Fails Updating `AppInstance`

If you see an error mentioning:

- `not authorized to perform: ec2:StopInstances`
- `not authorized to perform: ec2:ModifyInstanceAttribute`
- `not authorized to perform: ec2:DescribeVolumes`

that usually means the stack is still recovering from an older revision that tried to push application image changes through EC2 instance `UserData`, which forced a CloudFormation instance update.

The current deployment design avoids that by:

- keeping the app version rollout out of CloudFormation
- pushing the image to ECR separately
- restarting the Docker container on the instance through SSM

### `/api/health` stays unavailable after restart

If the instance is reachable but deploy verification still fails on `/api/health`, treat it as an application stall rather than a simple network failure.

Recommended checks:

- CloudWatch application logs in `/aws/ec2/<app-name>/<environment>/<region>`
- SSM inspection using [`scripts/deploy/inspect-container-state.sh`](../scripts/deploy/inspect-container-state.sh)
- kernel or console output for OOM events
- whether the current `instance_type` is too small for the region's auction volume

### Deploy Workflow Does Not Start

`Deploy Production` only runs after `App PR Checks` succeeds on `master`.

Make sure:

- the push actually reached `master`
- `App PR Checks` finished successfully
- the workflow name still matches `App PR Checks`

### Docker Build Rebuilds The Entire App

The current setup avoids that by uploading the `.war` from CI and building the Docker image from that artifact. If you see Maven or Kotlin compilation inside the Docker build, the workflow likely reverted away from the artifact-based path.
