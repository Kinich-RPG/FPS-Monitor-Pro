package com.kinich.windowscursor;
interface IUserService {
    void destroy() = 16777114;
    int getPointerSpeed() = 2;
    void setPointerSpeed(int value) = 3;
    String applyWindowsCursor() = 4;
    String restoreSystemCursor() = 5;
    String getCursorApiStatus() = 6;
}
