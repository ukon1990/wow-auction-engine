import type { ValidationError } from '@angular/forms/signals';

export interface FieldFeedbackState {
  readonly touched: boolean;
  readonly invalid: boolean;
  readonly errors: readonly ValidationError.WithOptionalFieldTree[];
  /** Message set by the parent (for example a server error); shown regardless of touched. */
  readonly error: string;
}

/**
 * Validation errors appear once the field was touched (blur, or a form submit that marks every field
 * touched), so an untouched form does not open with red fields.
 */
export function visibleErrorLines(state: FieldFeedbackState): string[] {
  if (state.touched && state.errors.length > 0) {
    return state.errors
      .map((fieldError) => fieldError.message)
      .filter((message): message is string => !!message);
  }
  return state.error ? [state.error] : [];
}

export function isShownInvalid(state: FieldFeedbackState): boolean {
  return state.error.length > 0 || (state.touched && (state.invalid || state.errors.length > 0));
}

/** Ids for `aria-describedby`: error lines, disabled reasons and hint of one field. */
export function describedByIds(
  fieldId: string,
  parts: {
    readonly errorCount: number;
    readonly disabledReasons: boolean;
    readonly hint: boolean;
    /** Ids of messages outside the control, such as a problem shown under a row of controls. */
    readonly extra?: string;
  },
): string | null {
  const ids = Array.from({ length: parts.errorCount }, (_, index) => `${fieldId}-error-${index}`);
  if (parts.disabledReasons) ids.push(`${fieldId}-disabled`);
  if (parts.hint) ids.push(`${fieldId}-hint`);
  if (parts.extra) ids.push(parts.extra);
  return ids.length > 0 ? ids.join(' ') : null;
}
