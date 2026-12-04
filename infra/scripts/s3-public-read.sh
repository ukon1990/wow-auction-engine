#!/usr/bin/env bash
# Makes the desktop app's static files publicly readable (docs/desktop-app.md, "Static files"):
# addon-data/* in every regional bucket (market and community files), releases/* in wah-data-eu (app and addon
# releases). Reads each bucket's current policy and adds or replaces only the statement "TradewrightDesktopPublicRead";
# every other statement (for example the one for media/) stays as it is. Read and write only, never delete.
#
#   infra/scripts/s3-public-read.sh            # prints the merged policy per bucket (dry run)
#   infra/scripts/s3-public-read.sh --apply    # writes it
#
# Needs the AWS CLI with credentials that may read and put bucket policies. A bucket whose Block Public Access blocks
# public policies refuses the write; the script says so and stops.
set -euo pipefail

apply=false
[[ "${1:-}" == "--apply" ]] && apply=true

declare -A prefixes=(
  [wah-data-eu]="addon-data releases"
  [wah-data-us]="addon-data"
  [wah-data-as]="addon-data"
)

for bucket in wah-data-eu wah-data-us wah-data-as; do
  # Only "no policy yet" may start from an empty policy; any other read error stops, so a write can never drop the
  # statements we could not read.
  if ! current="$(aws s3api get-bucket-policy --bucket "$bucket" --query Policy --output text 2>/tmp/s3-public-read.err)"; then
    if grep -q NoSuchBucketPolicy /tmp/s3-public-read.err; then
      current='{}'
    else
      echo "Could not read the policy of $bucket:" >&2
      cat /tmp/s3-public-read.err >&2
      exit 1
    fi
  fi
  merged="$(BUCKET="$bucket" PREFIXES="${prefixes[$bucket]}" CURRENT="$current" python3 - <<'PY'
import json, os
bucket, prefixes = os.environ["BUCKET"], os.environ["PREFIXES"].split()
policy = json.loads(os.environ["CURRENT"] or "{}") or {}
policy.setdefault("Version", "2012-10-17")
sid = "TradewrightDesktopPublicRead"
statements = [s for s in policy.get("Statement", []) if s.get("Sid") != sid]
statements.append({
    "Sid": sid,
    "Effect": "Allow",
    "Principal": "*",
    "Action": "s3:GetObject",
    "Resource": [f"arn:aws:s3:::{bucket}/{prefix}/*" for prefix in prefixes],
})
policy["Statement"] = statements
print(json.dumps(policy, indent=2))
PY
)"
  echo "== $bucket (${prefixes[$bucket]})"
  echo "$merged"
  if $apply; then
    if ! aws s3api put-bucket-policy --bucket "$bucket" --policy "$merged"; then
      echo "Could not write the policy of $bucket. If the error mentions BlockPublicPolicy, the bucket's Block Public Access" >&2
      echo "settings forbid public policies; check how media/ is made public there before changing anything." >&2
      exit 1
    fi
    echo "Applied to $bucket."
  fi
done
$apply || echo "Dry run. Run again with --apply to write these policies."
