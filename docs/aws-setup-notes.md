# AWS Setup Notes — ABSLI DevSecOps PoC (Module 07)

Step-by-step reference of every AWS CLI command used in this Poc.

> **Region:** `ap-south-1` (Mumbai)
> **Note:** Replace `<ACCOUNT_ID>` with your 12-digit AWS account ID and `<GITHUB_OWNER>/<REPO_NAME>` with your GitHub repository. Never commit real access keys or secret values to Git.

---

## Step 3A — AWS ECR (Private Docker Registry)

### Purpose
Stores the `policy-service` Docker image (and later its digital signature and attestations) with immutable tags so pushed builds cannot be overwritten.

### Command
```powershell
aws ecr create-repository `
  --repository-name policy-service `
  --region ap-south-1 `
  --image-tag-mutability IMMUTABLE `
  --image-scanning-configuration scanOnPush=true `
  --encryption-configuration encryptionType=AES256
```

### Flag Breakdown
| Flag | Why we use it |
|---|---|
| `--repository-name policy-service` | Creates a private repo at `<ACCOUNT_ID>.dkr.ecr.ap-south-1.amazonaws.com/policy-service`. |
| `--region ap-south-1` | Places the registry in Mumbai. |
| `--image-tag-mutability IMMUTABLE` | Prevents anyone from overwriting an existing tag (e.g., `<commit-sha>`). |
| `--image-scanning-configuration scanOnPush=true` | Automatically scans pushed images for known CVEs. |
| `--encryption-configuration encryptionType=AES256` | Encrypts stored images at rest. |

**Status:** Completed.

---

## Step 3B — GitHub OIDC Provider & IAM Role

### Purpose
Lets GitHub Actions authenticate to AWS using short-lived (~1 hour) temporary tokens instead of storing permanent AWS access keys in GitHub Secrets.

### 1. Register GitHub as a trusted OIDC Provider
```powershell
aws iam create-open-id-connect-provider `
  --url https://token.actions.githubusercontent.com `
  --client-id-list sts.amazonaws.com
```
- `--url`: GitHub's official token issuer URL.
- `--client-id-list sts.amazonaws.com`: Allows tokens intended for AWS STS (Security Token Service).

### 2. Create Trust Policy (`github-trust-policy.json`)
Controls **who** is allowed to assume the IAM role. Locked down to a single repo and the `main` branch.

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
          "token.actions.githubusercontent.com:aud": "sts.amazonaws.com",
          "token.actions.githubusercontent.com:sub": "repo:<GITHUB_OWNER>@<OWNER_ID>/<REPO_NAME>@<REPO_ID>:ref:refs/heads/main"
        }
      }
    }
  ]
}
```
> **Real-world note (GitHub OIDC immutable IDs):** Newer GitHub repos include numeric owner and repo IDs (`@<OWNER_ID>` and `@<REPO_ID>`) inside the `sub` claim to prevent repo-rename/recreation spoofing. If `AssumeRoleWithWebIdentity` fails with `AccessDenied`, inspect the exact `Username` claim GitHub sent in AWS CloudTrail:
> ```powershell
> aws cloudtrail lookup-events `
>   --lookup-attributes AttributeKey=EventName,AttributeValue=AssumeRoleWithWebIdentity `
>   --region ap-south-1 --max-results 1
> ```

### 3. Create the IAM Role
```powershell
aws iam create-role `
  --role-name absli-poc-github-actions `
  --assume-role-policy-document file://github-trust-policy.json `
  --description "ABSLI PoC role assumed by GitHub Actions via OIDC"
```

### 4. Create Least-Privilege Permissions Policy (`ecr-push-policy.json`)
Controls **what** the role is allowed to do (only log in to ECR and push/pull `policy-service`).

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Sid": "ECRAuthToken",
      "Effect": "Allow",
      "Action": "ecr:GetAuthorizationToken",
      "Resource": "*"
    },
    {
      "Sid": "ECRPushPullPolicyService",
      "Effect": "Allow",
      "Action": [
        "ecr:BatchCheckLayerAvailability",
        "ecr:CompleteLayerUpload",
        "ecr:GetDownloadUrlForLayer",
        "ecr:InitiateLayerUpload",
        "ecr:PutImage",
        "ecr:UploadLayerPart",
        "ecr:BatchGetImage",
        "ecr:DescribeImages",
        "ecr:DescribeRepositories"
      ],
      "Resource": "arn:aws:ecr:ap-south-1:<ACCOUNT_ID>:repository/policy-service"
    }
  ]
}
```
> `ecr:GetAuthorizationToken` requires `"Resource": "*"` in AWS IAM. All other actions are scoped strictly to the `policy-service` repository.

### 5. Attach the Permissions Policy to the Role
```powershell
aws iam put-role-policy `
  --role-name absli-poc-github-actions `
  --policy-name ECRPushPolicy `
  --policy-document file://ecr-push-policy.json
```

**Status:** Completed.

---

## Step 3C — AWS Secrets Manager

### Purpose
Stores runtime configuration secrets outside source code and Docker images. In our app, `APP_SECRET_KEY` is injected at container start so `GET /api/v1/info` returns `"secretConfigured": true` without exposing the value.

### Command
```powershell
# In Windows PowerShell 5.1, passing JSON via a temp file avoids quote-stripping issues
aws secretsmanager create-secret `
  --name absli-poc/policy-service `
  --description "Demo runtime secret for ABSLI policy-service PoC" `
  --region ap-south-1 `
  --secret-string file://poc-secret.json
```
*(Delete `poc-secret.json` right after creating the secret so no plaintext copy stays on disk.)*

### Flag Breakdown
| Flag | Why we use it |
|---|---|
| `--name absli-poc/policy-service` | Folder-style naming makes IAM policies easy to scope per app. |
| `--description` | Documents what the secret is for. |
| `--region ap-south-1` | Stores the secret in the same region as ECR. |
| `--secret-string` | JSON key/value format so multiple keys can share one secret. |

**Status:** Completed.

---

## Useful Verification Commands
```powershell
# Check which AWS identity and account your CLI is using
aws sts get-caller-identity

# List ECR repositories
aws ecr describe-repositories --region ap-south-1

# List IAM OIDC providers
aws iam list-open-id-connect-providers

# Inspect the GitHub Actions IAM role
aws iam get-role --role-name absli-poc-github-actions

# Check the secret exists (metadata only — does not print the secret value)
aws secretsmanager describe-secret --secret-id absli-poc/policy-service --region ap-south-1
```

---

## Step 4A — Lightweight EC2 Self-Hosted Runner Host (`absli-poc-host`)

### Purpose
Creates a single Ubuntu 24.04 `t3.medium` VM (2 vCPU, 4 GiB RAM) that hosts the PoC's Build runner, Deploy runner, SPIRE (Step 5), and Rekor (Step 6). Uses **AWS SSM Session Manager** instead of SSH keys so **zero inbound ports** are opened.

### 1. Create EC2 Trust Policy (`ec2-trust-policy.json`)
```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Principal": { "Service": "ec2.amazonaws.com" },
      "Action": "sts:AssumeRole"
    }
  ]
}
```

### 2. Create IAM Role & Instance Profile (SSM Access)
```powershell
aws iam create-role `
  --role-name absli-poc-ec2-role `
  --assume-role-policy-document file://ec2-trust-policy.json `
  --description "ABSLI PoC EC2 role for SSM Session Manager access"

aws iam attach-role-policy `
  --role-name absli-poc-ec2-role `
  --policy-arn arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore

aws iam create-instance-profile --instance-profile-name absli-poc-ec2-role

aws iam add-role-to-instance-profile `
  --instance-profile-name absli-poc-ec2-role `
  --role-name absli-poc-ec2-role
```

### 3. Create Zero-Inbound Security Group
```powershell
$sgId = aws ec2 create-security-group `
  --group-name absli-poc-runner-sg `
  --description "ABSLI PoC EC2 host - outbound only (SSM + GitHub runner)" `
  --vpc-id <DEFAULT_VPC_ID> `
  --region ap-south-1 `
  --query "GroupId" --output text
```
- **Inbound rules:** None (SSM and GitHub Actions both connect outbound over HTTPS).

### 4. Find Latest Ubuntu 24.04 LTS AMI & Create Disk Config (`block-device-mappings.json`)
```powershell
aws ec2 describe-images `
  --owners 099720109477 `
  --region ap-south-1 `
  --filters "Name=name,Values=ubuntu/images/hvm-ssd-gp3/ubuntu-noble-24.04-amd64-server-*" "Name=state,Values=available" `
  --query "sort_by(Images, &CreationDate)[-1].[ImageId,Name]" `
  --output text
```
```json
[
  {
    "DeviceName": "/dev/sda1",
    "Ebs": {
      "VolumeSize": 30,
      "VolumeType": "gp3",
      "Encrypted": true,
      "DeleteOnTermination": true
    }
  }
]
```

### 5. Launch the EC2 Instance (IMDSv2 Enforced)
```powershell
aws ec2 run-instances `
  --region ap-south-1 `
  --image-id <UBUNTU_24_04_AMI_ID> `
  --instance-type t3.medium `
  --security-group-ids $sgId `
  --iam-instance-profile Name=absli-poc-ec2-role `
  --block-device-mappings file://block-device-mappings.json `
  --metadata-options "HttpTokens=required,HttpEndpoint=enabled" `
  --tag-specifications "ResourceType=instance,Tags=[{Key=Name,Value=absli-poc-host},{Key=Project,Value=ABSLI-Module07-PoC}]"
```
| Flag | Why we use it |
|---|---|
| `--instance-type t3.medium` | 4 GiB RAM handles Maven, Docker, SPIRE, and Rekor comfortably (~₹3.80/hr only while running). |
| `--iam-instance-profile` | Lets the VM talk to AWS SSM without storing access keys on disk. |
| `Encrypted: true` | Encrypts the 30 GB EBS root volume at rest. |
| `HttpTokens=required` | Enforces **IMDSv2**, protecting instance metadata from SSRF attacks. |

**Status:** Completed.

### Cost-Saving Commands (Stop / Start EC2 when taking a break)
```powershell
# Stop EC2 (compute drops to ₹0/hr immediately)
aws ec2 stop-instances --instance-ids <INSTANCE_ID> --region ap-south-1

# Start EC2 again
aws ec2 start-instances --instance-ids <INSTANCE_ID> --region ap-south-1
```

---

## Step 4B — Install Docker & Register 2 Self-Hosted Runners

### Purpose
Sets up two separate GitHub Actions runner agents on `absli-poc-host` (matching Slide 10's Build vs. Deploy separation) running as a non-root Linux user **`ghrunner`**.

### 1. Prepare VM (run in AWS Console → EC2 → Connect → Session Manager)
```bash
sudo apt-get update -y && sudo apt-get install -y curl jq unzip ca-certificates gnupg
curl -fsSL https://get.docker.com | sudo sh

# Dedicated non-root user for CI jobs + docker group access
sudo useradd -m -s /bin/bash ghrunner || true
sudo usermod -aG docker ghrunner

# 2 GB swap buffer to avoid OOM crashes when Maven + Rekor + SPIRE share 4 GB RAM
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

### 2. Download, Verify SHA-256 & Extract Runner (as `ghrunner`)
```bash
sudo -iu ghrunner
mkdir runner-build && cd runner-build

# Exact commands from GitHub → Settings → Actions → Runners → New self-hosted runner
curl -o actions-runner-linux-x64-2.338.2.tar.gz -L https://github.com/actions/runner/releases/download/v2.338.2/actions-runner-linux-x64-2.338.2.tar.gz
echo "baebf204307bac6193480852732f0aba2ae97b6c5597c244f4d5558390147c40  actions-runner-linux-x64-2.338.2.tar.gz" | shasum -a 256 -c
tar xzf ./actions-runner-linux-x64-2.338.2.tar.gz
```
> Validating the SHA-256 checksum ensures the runner installer wasn't tampered with in transit.

### 3. Configure & Start `absli-build`
```bash
./config.sh --url https://github.com/<GITHUB_OWNER>/<REPO_NAME> --token <RUNNER_TOKEN>
# Prompts: Default group (Enter), name: absli-build, label: absli-build, work folder (Enter)

exit
sudo bash -c "cd /home/ghrunner/runner-build && ./svc.sh install ghrunner"
sudo bash -c "cd /home/ghrunner/runner-build && ./svc.sh start"
sudo bash -c "cd /home/ghrunner/runner-build && ./svc.sh status"
```

### 4. Repeat for `absli-deploy`
```bash
sudo -iu ghrunner
mkdir runner-deploy && cd runner-deploy
cp ~/runner-build/actions-runner-linux-x64-2.338.2.tar.gz .
tar xzf ./actions-runner-linux-x64-2.338.2.tar.gz
./config.sh --url https://github.com/<GITHUB_OWNER>/<REPO_NAME> --token <RUNNER_TOKEN>
# Prompts: Default group (Enter), name: absli-deploy, label: absli-deploy, work folder (Enter)

exit
sudo bash -c "cd /home/ghrunner/runner-deploy && ./svc.sh install ghrunner"
sudo bash -c "cd /home/ghrunner/runner-deploy && ./svc.sh start"
sudo bash -c "cd /home/ghrunner/runner-deploy && ./svc.sh status"
```

### 5. Public-Repo Workflow Guard (`ci.yml`)
```yaml
runner: ${{ github.ref == 'refs/heads/main' && 'absli-build' || 'ubuntu-latest' }}
```
- `main` pushes run on our AWS EC2 runner (`absli-build`).
- External pull requests stay on GitHub's throwaway `ubuntu-latest` VM.

**Status:** Completed.

---

## Step 5 — Central SPIRE Server, Agent & Node Attestation

### Purpose
Implements **SPIFFE/SPIRE** workload identity on `absli-poc-host` (Module 07 & Slide 10):
- `spire-server` issues short-lived (`1h`) X.509 **SVID** certificates under trust domain `absli.poc`.
- `spire-agent` verifies the VM via **node attestation** (`join_token`) and exposes `/opt/spire/sockets/agent.sock`.
- Only Linux user **`ghrunner`** receives `spiffe://absli.poc/runner/absli-poc-host` (any other user is denied).

### 1. Download, Verify SHA-256 & Install SPIRE (`v1.17.0`) into `/opt/spire`
```bash
curl -fsSL -o ~/spire.tar.gz https://github.com/spiffe/spire/releases/download/v1.17.0/spire-1.17.0-linux-amd64-musl.tar.gz
echo "2ffa4098362be3206c59c6c9a3bea0a04ad16f72f69075e864c1559a3aafa318  $HOME/spire.tar.gz" | sha256sum -c
sudo mkdir -p /opt/spire
sudo tar -xzf ~/spire.tar.gz -C /opt/spire --strip-components=1
rm -f ~/spire.tar.gz
```

### 2. Configure & Start `spire-server` (`/opt/spire/conf/server/server.conf`)
- Trust domain: `absli.poc`
- Admin socket: `/tmp/spire-server/private/api.sock`
- Bind: `127.0.0.1:8081` (`gRPC + mTLS`)
- Plugins: `DataStore "sql"` (sqlite3), `NodeAttestor "join_token"`, `KeyManager "disk"`
- Managed via `systemd` service `/etc/systemd/system/spire-server.service`

```bash
sudo /opt/spire/bin/spire-server healthcheck -socketPath /tmp/spire-server/private/api.sock
```

### 3. Bootstrap Trust Bundle, Generate Join Token & Start `spire-agent`
```bash
# Export public root CA bundle
sudo /opt/spire/bin/spire-server bundle show -format pem -socketPath /tmp/spire-server/private/api.sock \
  | sudo tee /opt/spire/data/agent/bundle.crt > /dev/null

# Generate one-time join token for node attestation
JOIN_TOKEN=$(sudo /opt/spire/bin/spire-server token generate \
  -socketPath /tmp/spire-server/private/api.sock \
  -spiffeID spiffe://absli.poc/node/absli-poc-host | awk '{print $2}')

# First run performs node attestation and persists SVID in /opt/spire/data/agent
sudo /opt/spire/bin/spire-agent run -config /opt/spire/conf/agent/agent.conf -joinToken "$JOIN_TOKEN"
# (Ctrl+C after "Node attestation was successful", then enable/start spire-agent.service without -joinToken)
```
> In production AWS, `NodeAttestor "aws_iid"` can verify EC2 Instance Identity Documents automatically instead of a manual join token.

### 4. Register Workload Entry & Verify Positive/Negative Access
```bash
# Register ghrunner under the attested agent's SPIFFE ID
sudo /opt/spire/bin/spire-server entry create \
  -socketPath /tmp/spire-server/private/api.sock \
  -parentID spiffe://absli.poc/spire/agent/join_token/<AGENT_TOKEN_UUID> \
  -spiffeID spiffe://absli.poc/runner/absli-poc-host \
  -selector unix:user:ghrunner

# Positive test (succeeds — returns 1h X.509 SVID)
sudo -u ghrunner /opt/spire/bin/spire-agent api fetch x509 -socketPath /opt/spire/sockets/agent.sock

# Negative test (denied — PermissionDenied: no identity issued)
/opt/spire/bin/spire-agent api fetch x509 -socketPath /opt/spire/sockets/agent.sock
```

**Status:** Completed.

---

*Upcoming sections (we'll append each step as we build it): Step 6 (Rekor), Step 7 (AWS KMS Signing), Cleanup Commands.*
