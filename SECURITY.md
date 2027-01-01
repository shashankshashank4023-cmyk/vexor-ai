# Security Policy

## Reporting a Vulnerability
If you discover a security vulnerability (for example in webhook HMAC verification, AES-256-GCM secret handling, JWT RBAC, or secret scanning), **please do not open a public issue**.

Report privately via:
- GitHub Private Vulnerability Reporting (Security tab → *Report a vulnerability*)
- Or email: shashankshashank4023@gmail.com

Include reproduction steps, affected files/endpoints, and potential impact. Please allow reasonable time for triage and a fix before public disclosure.

## Hardening Notes
- Set strong non-default values for VEXOR_JWT_SECRET, VEXOR_WEBHOOK_ENCRYPTION_KEY, and database/Redis credentials in any deployed environment.