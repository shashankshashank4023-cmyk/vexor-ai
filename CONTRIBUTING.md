# Contributing to Vexor AI

Thanks for contributing! Issues labeled good first issue or help wanted are great starting points.

## Local Setup
- **Backend:** Java 21, Maven, Docker (for PostgreSQL + pgvector, Redis, and Testcontainers integration tests)
- **Frontend:** Node.js + npm/Vite inside exor-ui/

`ash
# Run full Maven verification suite (requires Docker for Testcontainers)
mvn verify

# Run frontend locally
cd vexor-ui && npm install && npm run dev
`

## Pull Request Guidelines
1. Fork the repository and branch from main.
2. Keep changes focused and include unit or integration tests where applicable.
3. Never commit secrets, real webhook keys, or API tokens.
4. Confirm GitHub Actions CI is green before requesting review.