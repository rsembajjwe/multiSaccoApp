CREATE UNIQUE INDEX uq_loan_paid_signed_form
    ON loans (tenant_id, lower(signed_form_reference))
    WHERE application_source = 'staff_recorded_paid_form';
