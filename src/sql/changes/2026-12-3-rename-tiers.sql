-- This rename old tiers and adds one
-- TODO don't commit this migration and 2026-11-23-update-tiers.sql pick one
-- this one leaves around the tier1_basic_paid tier which could be a problem

ALTER TYPE subscription_tier RENAME VALUE 'tier1_free_registered' TO 'community';
ALTER TYPE subscription_tier RENAME VALUE 'tier2_pro' TO 'small_utility';
ALTER TYPE subscription_tier RENAME VALUE 'tier3_enterprise' TO 'enterprise';
ALTER TYPE subscription_tier ADD VALUE 'mid_range_utility' AFTER 'small_utility';
