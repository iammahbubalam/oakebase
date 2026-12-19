# Security policy

Oakebase handles money, stock and personal data. Please report a security problem privately, so it can
be fixed before anyone can use it.

## Report a vulnerability

**Do not open a public issue, discussion or pull request for a security problem.**

1. Use GitHub's private reporting: the **Security** tab of this repository → **Report a vulnerability**
   (https://github.com/iammahbubalam/oakebase/security/advisories/new).
2. If that is not available to you, email the maintainer, Md. Mahbub Alam, at the address on
   https://github.com/iammahbubalam.

Include what you can:

- what an attacker can do, and what they need first (an account? which permission? at which scope?);
- the steps or requests that reproduce it, against a development setup;
- the commit or version you tested;
- any idea you have for the fix.

## What happens next

| When | What |
|---|---|
| Within 7 days | You get an acknowledgement. |
| Within 14 days | You get an assessment: confirmed or not, and how severe. |
| Before disclosure | The fix is prepared privately; you are told when it will be released. |
| At release | A GitHub security advisory is published. You are credited, if you want to be. |

Please do not disclose the problem publicly until a fix is released, or until 90 days after your report,
whichever comes first.

## Supported versions

Oakebase is pre-1.0. Security fixes go to the `main` branch and to the latest release only.

## What counts

Especially welcome: any way to

- read or change a record outside the scopes (company, org unit, location) a user was granted;
- act without the required permission, or escalate your own permissions or roles;
- tell which record ids exist outside your scope (they must answer 404 exactly like a missing id);
- change or delete a ledger row (journal, stock movement, audit log, payment allocation);
- replay a request so that it takes effect twice;
- forge, reuse or extend a session or token.

Not a vulnerability: the development defaults in `docker-compose.yml`, `.env.example` and
`application-dev.yaml` (for example the `oakebase` database password). They are for local development
only; the production profile has no defaults and refuses to start without its secrets.
