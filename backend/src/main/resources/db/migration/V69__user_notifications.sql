-- Central in-app notifications. Every module records a notification for the people who must act on a business event
-- (interview assigned, leave decided, requisition awaiting approval, waybill to sign, ...). A row is written in the same
-- transaction as the business change, so a rolled-back change never leaves a notification behind and a committed one
-- always has its notification (transactional outbox). Push and live delivery happen after commit and are tracked here
-- so failed pushes can be retried.
CREATE TABLE user_notifications (
    id UUID PRIMARY KEY,
    recipient_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    -- what happened (INTERVIEW_ASSIGNED, REQUISITION_AWAITING_APPROVAL, ...) and the module it belongs to
    type VARCHAR(60) NOT NULL,
    module VARCHAR(20) NOT NULL,
    category VARCHAR(20) NOT NULL,
    priority VARCHAR(10) NOT NULL DEFAULT 'NORMAL',
    title VARCHAR(160) NOT NULL,
    message VARCHAR(1000) NOT NULL,
    action_label VARCHAR(60),
    action_url VARCHAR(500),
    related_type VARCHAR(60),
    related_id UUID,
    -- the business event this came from: the same event processed twice never notifies the same person twice
    event_key VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    read_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ,
    -- push / live delivery after commit
    delivery_status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
    delivery_attempts INT NOT NULL DEFAULT 0,
    last_delivery_error VARCHAR(500),
    delivered_at TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ,
    CONSTRAINT uq_user_notifications_event UNIQUE (recipient_user_id, event_key)
);
CREATE INDEX idx_user_notifications_inbox ON user_notifications (recipient_user_id, created_at DESC);
CREATE INDEX idx_user_notifications_unread ON user_notifications (recipient_user_id) WHERE read_at IS NULL;
CREATE INDEX idx_user_notifications_delivery ON user_notifications (delivery_status, next_attempt_at)
    WHERE delivery_status IN ('PENDING', 'FAILED');
