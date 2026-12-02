package com.taskmesh.job.domain;

/**
 * Supported background job handler types (SPEC Section 4.A).
 */
public enum JobType {
    REPORT_GENERATION,
    TEXT_PROCESSING,
    WEBHOOK_DELIVERY,
    PDF_GENERATION,
    EMAIL_NOTIFICATION,
    DATA_CLEANING,
    IMAGE_PROCESSING,
    DOCUMENT_INTELLIGENCE
}
