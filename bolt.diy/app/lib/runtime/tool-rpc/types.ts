export interface AutoSaveFailureDetails {
  failedFiles?: string[];
  reason: string;
}

export class AutoSaveError extends Error {
  readonly details: AutoSaveFailureDetails;

  constructor(message: string, details: AutoSaveFailureDetails) {
    super(message);
    this.name = 'AutoSaveError';
    this.details = details;
  }
}
