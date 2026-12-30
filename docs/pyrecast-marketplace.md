# Pyrecast on Google Cloud Marketplace

## Table of Contents
- [Overview](#overview)
- [The Customer's Browser](#the-customers-browser)
- [Google's Events](#googles-events)
- [Access by Tier](#access-by-tier)

## Overview

This integration lets a company buy a Pyrecast plan on Google Cloud Marketplace and pay for it on its Google bill.
Pyrecast handles no payment: it sets up the customer's organization and gives it the subscription tier of the plan.

Google reaches Pyrecast in two ways: it sends the customer's browser, and it posts events about the purchase to a [Pub/Sub](https://cloud.google.com/pubsub/docs/overview) queue.
Neither waits for the other, and they meet at the organization.

```mermaid
flowchart TB
    G([Google Cloud Marketplace])-- "new customer" -->A(Sign-up);
    A-- "register or log in" -->B(Organization set-up);
    B-- "creates or links" -->O[("Organization<br>status and tier")];
    G-- "purchase events" -->C(Listener);
    C-- "sets status and tier" -->O;
    O-->D(Access by tier);
    G-- "returning customer" -->E(Login from Google);
    E-->D;
```

Most of the code is in `pyregence.marketplace` and the namespaces under it, and the settings are under `:pyregence.marketplace/config` in `config.default.edn`.

## The Customer's Browser

Google sends the browser with a signed token (a JWT) that names the buying account and the Google user.

1. **Sign-up** (`marketplace/signup`, `/marketplace-signup`) checks the token and asks Google to approve the account.
   It then sends the customer to register, or to log in if Pyrecast already knows the Google user.
2. **Organization set-up** (`marketplace/complete-signup!`) runs when a new customer finishes logging in, in the same browser and within 24 hours of arriving from Google.
   For someone new to Pyrecast, that is the click on the emailed confirmation link.
   A new organization starts as `pending`, on the free tier, with the customer as its admin.
   A customer who already has an organization gets that one linked to the purchase, and it keeps its tier until the purchase is active.
   An organization that is already linked to another Marketplace account stays as it is.
3. **Login from Google** (`authentication/marketplace-sso-login`, `/marketplace-login`) is for a returning customer, who clicks "Manage on provider" in Google's console.
   It checks the token and logs the customer in, with no password.
   Two-factor authentication still applies, and a Google user that Pyrecast doesn't know gets the login page.

## Google's Events

The listener (`marketplace.pubsub`) asks the queue for new events about every 30 seconds by default, and `marketplace.handlers` acts on each one.
It only runs when `:enabled` is true under `:pyregence.marketplace/config` in `config.edn`. The default is `false`.

| Event | What Pyrecast does |
| :--- | :--- |
| `ENTITLEMENT_CREATION_REQUESTED` | Approves the purchase with Google. |
| `ENTITLEMENT_ACTIVE` | Sets the status to `active` and the tier to the one `provisioning/plan-id->tier` has for the plan. |
| `ENTITLEMENT_PLAN_CHANGE_REQUESTED` | Approves the change with Google. |
| `ENTITLEMENT_PLAN_CHANGED` | Sets the tier of the new plan. |
| `ENTITLEMENT_PENDING_CANCELLATION` | Sets the status to `pending_cancellation`. The tier stays. |
| `ENTITLEMENT_CANCELLATION_REVERTED` | Does the same as `ENTITLEMENT_ACTIVE`. |
| `ENTITLEMENT_CANCELLED` | Sets the status to `cancelled`, moves the organization to the free tier and archives it. |
| `ENTITLEMENT_SUSPENDED` | Sets the status to `suspended` and moves the organization to the free tier until it is active again. Google's list of events doesn't have it yet. |
| `ENTITLEMENT_DELETED`, `ACCOUNT_DELETED` | Once the account is found, removes the link to Google, sets the status to `none` and the tier to free. |

Once the organization is set up, the events move its status along these arrows, by the rules in `organization_functions.sql`:

```mermaid
stateDiagram-v2
    direction TB
    [*] --> pending: organization set-up
    pending --> active: purchase active
    active --> pending_cancellation: requested
    pending_cancellation --> active: undone
    pending_cancellation --> cancelled
    active --> cancelled
    active --> suspended
    pending_cancellation --> suspended
    suspended --> active: active again
    suspended --> cancelled
```

The two delete events work from any status and lead to `none`, and a plan change only applies while the status is `active`.
A `cancelled` organization can't go back to `active`: a new purchase on the same Google account only activates after a delete event removes the link and the organization is set up again.

A plan that is missing from `plan-id->tier` gets the free tier.
Most events that fail, for example an activation before the organization exists, are tried five times and then dropped with an error in the log.
If an activation is dropped because the customer registered too late, the purchase is active at Google but the new organization stays `pending` on the free tier, and Pyrecast does not retry it later.
`ENTITLEMENT_CANCELLED` and `ENTITLEMENT_DELETED` are not retried when Pyrecast can't get the account from Google: they are dropped at once with a warning in the log, and the organization keeps its status and tier.
The remaining events are only logged.

## Access by Tier

The status says where the purchase stands, and the tier says what the customer can use.
Access looks at the tier, not at the status, and super admins and account managers skip the check.
When a request needs a tier, the server reads the organization's current one from the database (`handlers/current-subscription-tier`).
The session in which the organization was created gets the organization, and its tier, at the next login.
