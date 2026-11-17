package com.techmap.shared.exception;

public class AppException extends RuntimeException {

  public AppException(ErrorCode errorCode) {
    super(errorCode.getMessage());
    this.errorCode = errorCode;
  }

  private ErrorCode errorCode;
  private String detail;

  /** Adds a short reason (for example TOO_LONG) that is returned together with the error message. */
  public AppException(ErrorCode errorCode, String detail) {
    super(errorCode.getMessage() + ": " + detail);
    this.errorCode = errorCode;
    this.detail = detail;
  }

  public String getDetail() {
    return detail;
  }

  public ErrorCode getErrorCode() {
    return errorCode;
  }

  public void setErrorCode(ErrorCode errorCode) {
    this.errorCode = errorCode;
  }
}
