-- HR phase 11: training and development.
-- Courses (internal or external), enrolments (assigned by HR, requested by staff, or from a performance review
-- recommendation), attendance, results, certificates (stored as employee documents), and review recommendations.

CREATE TABLE hr_training_courses (
    id UUID PRIMARY KEY,
    title VARCHAR(160) NOT NULL,
    description TEXT,
    category VARCHAR(60),
    delivery VARCHAR(10) NOT NULL DEFAULT 'INTERNAL' CHECK (delivery IN ('INTERNAL', 'EXTERNAL')),
    provider VARCHAR(160),
    trainer VARCHAR(160),
    location VARCHAR(255),
    start_date DATE,
    end_date DATE,
    duration_hours NUMERIC(7, 2) NOT NULL DEFAULT 0 CHECK (duration_hours >= 0),
    -- Cost per participant (what one seat costs); expenditure = cost × participants who took part.
    cost_per_participant NUMERIC(12, 2) NOT NULL DEFAULT 0 CHECK (cost_per_participant >= 0),
    max_participants INT CHECK (max_participants IS NULL OR max_participants > 0),
    status VARCHAR(12) NOT NULL DEFAULT 'PLANNED' CHECK (status IN ('PLANNED', 'OPEN', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    prerequisites TEXT,
    prerequisite_course_id UUID REFERENCES hr_training_courses(id) ON DELETE SET NULL,
    certificate_valid_months INT CHECK (certificate_valid_months IS NULL OR certificate_valid_months > 0),
    -- NULL = every branch; otherwise the course is run by (and visible to) one branch.
    branch_id UUID REFERENCES branches(id),
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_training_course_dates CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date)
);
CREATE INDEX idx_training_courses_status ON hr_training_courses(status);

CREATE TABLE hr_training_recommendations (
    id UUID PRIMARY KEY,
    review_id UUID NOT NULL REFERENCES hr_reviews(id) ON DELETE CASCADE,
    -- The evaluation the text came from (NULL when HR added it by hand); one recommendation per evaluation.
    evaluation_id UUID UNIQUE REFERENCES hr_review_evaluations(id) ON DELETE SET NULL,
    employee_id UUID NOT NULL REFERENCES hr_employees(id),
    branch_id UUID REFERENCES branches(id),
    text TEXT NOT NULL,
    status VARCHAR(10) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'ASSIGNED', 'DISMISSED')),
    course_id UUID REFERENCES hr_training_courses(id) ON DELETE SET NULL,
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    resolved_by UUID REFERENCES users(id) ON DELETE SET NULL,
    resolved_at TIMESTAMPTZ
);
CREATE INDEX idx_training_recommendations_status ON hr_training_recommendations(status);

CREATE TABLE hr_training_enrollments (
    id UUID PRIMARY KEY,
    course_id UUID NOT NULL REFERENCES hr_training_courses(id) ON DELETE CASCADE,
    employee_id UUID NOT NULL REFERENCES hr_employees(id),
    branch_id UUID REFERENCES branches(id),
    status VARCHAR(12) NOT NULL
        CHECK (status IN ('REQUESTED', 'ENROLLED', 'REJECTED', 'WITHDRAWN', 'COMPLETED', 'FAILED', 'INCOMPLETE')),
    source VARCHAR(12) NOT NULL CHECK (source IN ('ASSIGNED', 'REQUESTED', 'RECOMMENDED')),
    recommendation_id UUID REFERENCES hr_training_recommendations(id) ON DELETE SET NULL,
    request_reason VARCHAR(1000),
    decided_by UUID REFERENCES users(id) ON DELETE SET NULL,
    decided_at TIMESTAMPTZ,
    decision_note VARCHAR(1000),
    hours_attended NUMERIC(7, 2) CHECK (hours_attended IS NULL OR hours_attended >= 0),
    completed_on DATE,
    assessment_score NUMERIC(6, 2),
    result_note VARCHAR(1000),
    certificate_document_id UUID REFERENCES hr_employee_documents(id) ON DELETE SET NULL,
    certificate_expires_on DATE,
    version BIGINT NOT NULL DEFAULT 0,
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_training_enrollment UNIQUE (course_id, employee_id)
);
CREATE INDEX idx_training_enrollments_employee ON hr_training_enrollments(employee_id);
CREATE INDEX idx_training_enrollments_cert_expiry ON hr_training_enrollments(certificate_expires_on);
