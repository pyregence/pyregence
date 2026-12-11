-- This rename old tiers,leaving around one old one (tier1_basic_paid) and adding one new one

ALTER TYPE subscription_tier RENAME VALUE 'tier1_free_registered' TO 'community';
ALTER TYPE subscription_tier RENAME VALUE 'tier2_pro' TO 'small_utility';
ALTER TYPE subscription_tier RENAME VALUE 'tier3_enterprise' TO 'enterprise';
ALTER TYPE subscription_tier ADD VALUE 'mid_range_utility' AFTER 'small_utility';
