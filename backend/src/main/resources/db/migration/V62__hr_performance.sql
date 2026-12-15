-- HR phase 10: performance reviews.
-- Templates hold weighted criteria and a rating scale; a cycle uses one template for a review period; every employee in a
-- cycle has one review; each review gathers evaluations (manager, self, supervisor, peer) with one rating per criterion.

CREATE TABLE hr_review_templates (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(1000),
    scale_min INT NOT NULL DEFAULT 1,
    scale_max INT NOT NULL DEFAULT 5,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_review_template_scale CHECK (scale_min >= 0 AND scale_max > scale_min AND scale_max <= 10)
);

CREATE TABLE hr_review_criteria (
    id UUID PRIMARY KEY,
    template_id UUID NOT NULL REFERENCES hr_review_templates(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    weight NUMERIC(6, 2) NOT NULL CHECK (weight > 0),
    sort_order INT NOT NULL DEFAULT 0
);
CREATE INDEX idx_review_criteria_template ON hr_review_criteria(template_id);

CREATE TABLE hr_review_cycles (
    id UUID PRIMARY KEY,
    name VARCHAR(160) NOT NULL,
    template_id UUID NOT NULL REFERENCES hr_review_templates(id),
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    self_due DATE,
    review_due DATE NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'OPEN', 'CLOSED')),
    self_assessment BOOLEAN NOT NULL DEFAULT TRUE,
    peer_reviews BOOLEAN NOT NULL DEFAULT FALSE,
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    opened_at TIMESTAMPTZ,
    closed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_review_cycle_period CHECK (period_end >= period_start)
);
CREATE INDEX idx_review_cycles_status ON hr_review_cycles(status);

CREATE TABLE hr_reviews (
    id UUID PRIMARY KEY,
    cycle_id UUID NOT NULL REFERENCES hr_review_cycles(id) ON DELETE CASCADE,
    employee_id UUID NOT NULL REFERENCES hr_employees(id),
    -- Branch and department at the time the employee was added: used for branch isolation and reporting.
    branch_id UUID REFERENCES branches(id),
    department_id UUID REFERENCES hr_departments(id) ON DELETE SET NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'IN_PROGRESS', 'SUBMITTED', 'REVIEWED', 'COMPLETED')),
    overall_score NUMERIC(5, 2),
    rating_label VARCHAR(40),
    recommendations TEXT,
    development_objectives TEXT,
    hr_comments TEXT,
    finalized_by UUID REFERENCES users(id) ON DELETE SET NULL,
    finalized_at TIMESTAMPTZ,
    released_by UUID REFERENCES users(id) ON DELETE SET NULL,
    released_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_review_cycle_employee UNIQUE (cycle_id, employee_id)
);
CREATE INDEX idx_reviews_employee ON hr_reviews(employee_id);
CREATE INDEX idx_reviews_branch ON hr_reviews(branch_id);

CREATE TABLE hr_review_evaluations (
    id UUID PRIMARY KEY,
    review_id UUID NOT NULL REFERENCES hr_reviews(id) ON DELETE CASCADE,
    kind VARCHAR(12) NOT NULL CHECK (kind IN ('MANAGER', 'SELF', 'SUPERVISOR', 'PEER')),
    evaluator_user_id UUID NOT NULL REFERENCES users(id),
    status VARCHAR(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SUBMITTED')),
    due_date DATE,
    weighted_score NUMERIC(5, 2),
    strengths TEXT,
    improvements TEXT,
    goals_achieved TEXT,
    challenges TEXT,
    training_recommendations TEXT,
    comments TEXT,
    submitted_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_review_evaluator UNIQUE (review_id, evaluator_user_id, kind)
);
CREATE INDEX idx_review_evaluations_evaluator ON hr_review_evaluations(evaluator_user_id, status);

CREATE TABLE hr_review_ratings (
    evaluation_id UUID NOT NULL REFERENCES hr_review_evaluations(id) ON DELETE CASCADE,
    criterion_id UUID NOT NULL REFERENCES hr_review_criteria(id),
    rating INT NOT NULL,
    comment VARCHAR(1000),
    PRIMARY KEY (evaluation_id, criterion_id)
);
