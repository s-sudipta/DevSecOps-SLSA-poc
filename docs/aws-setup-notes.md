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

*Upcoming sections (we'll append each step as we build it): Step 4 (EC2 Self-Hosted Runners), Step 5 (SPIRE), Step 6 (Rekor), Step 7 (AWS KMS Signing), Cleanup Commands.*
