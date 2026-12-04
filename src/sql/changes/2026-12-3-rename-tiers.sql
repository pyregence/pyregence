-- This updates current values, and renames the all but one of the existing tiers which presents some potential mis-communication in the future.
-- TODO don't add this migration and the update one. pick one

-- 1. Migrate existing values.
-- TODO check prod to see if these 4 UPDATEs are necessary
UPDATE organizations
SET subscription_tier = 'community'
WHERE subscription_tier = 'tier1_free_registered';

UPDATE organizations
SET subscription_tier = 'tier3_enterprise'
WHERE subscription_tier = 'enterprise';

-- TODO this UPDATEs needs to be based on customer size, i assume we don't have any customer-sizes so
-- any previous tier2_pros, if there are any, become a small utility, but ideally we would confirm this with sif and the prod deb
UPDATE organizations
SET subscription_tier = 'tier2_pro'
WHERE subscription_tier = 'small_utility';

-- This rename old tiers and adds one

ALTER TYPE subscription_tier RENAME VALUE 'tier1_free_registered' TO 'community';
ALTER TYPE subscription_tier RENAME VALUE 'tier2_pro' TO 'small_utility';
ALTER TYPE subscription_tier RENAME VALUE 'tier3_enterprise' TO 'enterprise';
ALTER TYPE subscription_tier ADD VALUE 'mid_range_utility' AFTER 'small_utility';
