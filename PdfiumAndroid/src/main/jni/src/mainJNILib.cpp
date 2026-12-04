#include "util.hpp"

extern "C" {
    #include <unistd.h>
    #include <sys/mman.h>
    #include <sys/stat.h>
    #include <errno.h>
    #include <string.h>
    #include <stdio.h>
    #include <stdlib.h>
    #include <math.h>
    #include <time.h>
}

#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/bitmap.h>
#include <utils/Mutex.h>
using namespace android;

#include <fpdfview.h>
#include <fpdf_doc.h>
#include <fpdf_text.h>
#include <fpdf_searchex.h>
#include <fpdf_annot.h>
#include <fpdf_formfill.h>
#include <fpdf_edit.h>
#include <fpdf_save.h>
#include <fpdf_progressive.h>
#include <fpdf_transformpage.h>
#include <string>

#include <algorithm>
#include <float.h>
#include <set>
#include <vector>

static Mutex sLibraryLock;

static int sLibraryReferenceCount = 0;

static volatile bool timingLogsEnabled = false;

static double monotonicMillis() {
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    return now.tv_sec * 1000.0 + now.tv_nsec / 1000000.0;
}


struct FdFileWrite {
    FPDF_FILEWRITE fileWrite;
    int fd;
};

static int writeBlockToFd(FPDF_FILEWRITE* fileWrite, const void* data, unsigned long size) {
    FdFileWrite* fdFileWrite = reinterpret_cast<FdFileWrite*>(fileWrite);
    const char* buffer = static_cast<const char*>(data);
    unsigned long remaining = size;
    while (remaining > 0) {
        ssize_t written = write(fdFileWrite->fd, buffer, remaining);
        if (written < 0) {
            if (errno == EINTR) {
                continue;
            }
            LOGE("Failed to write PDF save block. Error:%d", errno);
            return 0;
        }
        if (written == 0) {
            return 0;
        }
        buffer += written;
        remaining -= written;
    }
    return 1;
}

static bool setAnnotWideString(JNIEnv* env, FPDF_ANNOTATION annot, const char* key, jstring value) {
    if (value == NULL) {
        return true;
    }
    const jchar* chars = env->GetStringChars(value, NULL);
    if (chars == NULL) {
        return false;
    }
    jsize length = env->GetStringLength(value);
    std::vector<FPDF_WCHAR> wide(length + 1);
    for (jsize i = 0; i < length; i++) {
        wide[i] = static_cast<FPDF_WCHAR>(chars[i]);
    }
    wide[length] = 0;
    FPDF_BOOL result = FPDFAnnot_SetStringValue(annot, key, wide.data());
    env->ReleaseStringChars(value, chars);
    return result;
}

static std::vector<FPDF_WCHAR> getAnnotWideString(FPDF_ANNOTATION annot, const char* key);

static bool setAnnotAsciiString(FPDF_ANNOTATION annot, const char* key, const char* value) {
    std::vector<FPDF_WCHAR> wide;
    while (*value != '\0') {
        wide.push_back(static_cast<unsigned char>(*value));
        value++;
    }
    wide.push_back(0);
    return FPDFAnnot_SetStringValue(annot, key, wide.data());
}

static bool setAnnotWideValue(FPDF_ANNOTATION annot, const char* key, const std::vector<FPDF_WCHAR>& value) {
    std::vector<FPDF_WCHAR> terminated(value);
    terminated.push_back(0);
    return FPDFAnnot_SetStringValue(annot, key, terminated.data());
}

static std::string colorToHex(unsigned int red, unsigned int green, unsigned int blue) {
    char buffer[7];
    snprintf(buffer, sizeof(buffer), "%02X%02X%02X", red & 0xFF, green & 0xFF, blue & 0xFF);
    return std::string(buffer);
}

static bool hexDigitValue(FPDF_WCHAR digit, unsigned int* value) {
    if (digit >= '0' && digit <= '9') {
        *value = digit - '0';
        return true;
    }
    if (digit >= 'A' && digit <= 'F') {
        *value = digit - 'A' + 10;
        return true;
    }
    if (digit >= 'a' && digit <= 'f') {
        *value = digit - 'a' + 10;
        return true;
    }
    return false;
}

static bool parseHexColor(const std::vector<FPDF_WCHAR>& value,
                          unsigned int* red,
                          unsigned int* green,
                          unsigned int* blue) {
    if (value.size() != 6) {
        return false;
    }

    unsigned int components[3];
    for (int i = 0; i < 3; i++) {
        unsigned int high;
        unsigned int low;
        if (!hexDigitValue(value[i * 2], &high) || !hexDigitValue(value[i * 2 + 1], &low)) {
            return false;
        }
        components[i] = (high << 4) | low;
    }
    *red = components[0];
    *green = components[1];
    *blue = components[2];
    return true;
}

static bool getAnnotStoredColor(FPDF_ANNOTATION annot,
                                unsigned int* red,
                                unsigned int* green,
                                unsigned int* blue) {
    return parseHexColor(getAnnotWideString(annot, "MJColor"), red, green, blue);
}

static bool isPdfTokenDelimiter(char value) {
    return value == ' ' || value == '\n' || value == '\r' || value == '\t'
            || value == '[' || value == ']' || value == '(' || value == ')'
            || value == '<' || value == '>' || value == '{' || value == '}';
}

static bool parseDoubleToken(const std::string& token, double* value) {
    if (token.empty()) {
        return false;
    }
    char* end = NULL;
    double parsed = strtod(token.c_str(), &end);
    if (end == token.c_str() || *end != '\0') {
        return false;
    }
    *value = parsed;
    return true;
}

static unsigned int colorComponentToByte(double component) {
    double scaled = component <= 1.0 ? component * 255.0 : component;
    if (scaled < 0.0) {
        scaled = 0.0;
    }
    if (scaled > 255.0) {
        scaled = 255.0;
    }
    return static_cast<unsigned int>(round(scaled));
}

static bool setColorFromRecentNumbers(const std::vector<double>& recentNumbers,
                                      unsigned int* red,
                                      unsigned int* green,
                                      unsigned int* blue,
                                      unsigned int* alpha) {
    if (recentNumbers.size() < 3) {
        return false;
    }
    size_t start = recentNumbers.size() - 3;
    *red = colorComponentToByte(recentNumbers[start]);
    *green = colorComponentToByte(recentNumbers[start + 1]);
    *blue = colorComponentToByte(recentNumbers[start + 2]);
    *alpha = 255;
    return true;
}

static bool updateColorFromAppearanceToken(const std::string& token,
                                           const std::vector<double>& recentNumbers,
                                           unsigned int* red,
                                           unsigned int* green,
                                           unsigned int* blue,
                                           unsigned int* alpha) {
    if (token == "rg" || token == "RG" || token == "sc" || token == "SC"
            || token == "scn" || token == "SCN") {
        return setColorFromRecentNumbers(recentNumbers, red, green, blue, alpha);
    }
    if ((token == "g" || token == "G") && !recentNumbers.empty()) {
        unsigned int gray = colorComponentToByte(recentNumbers.back());
        *red = gray;
        *green = gray;
        *blue = gray;
        *alpha = 255;
        return true;
    }
    if ((token == "k" || token == "K") && recentNumbers.size() >= 4) {
        size_t start = recentNumbers.size() - 4;
        double cyan = recentNumbers[start];
        double magenta = recentNumbers[start + 1];
        double yellow = recentNumbers[start + 2];
        double black = recentNumbers[start + 3];
        *red = colorComponentToByte(1.0 - fmin(1.0, cyan + black));
        *green = colorComponentToByte(1.0 - fmin(1.0, magenta + black));
        *blue = colorComponentToByte(1.0 - fmin(1.0, yellow + black));
        *alpha = 255;
        return true;
    }
    return false;
}

static bool getAnnotAppearanceStreamColor(FPDF_ANNOTATION annot,
                                          unsigned int* red,
                                          unsigned int* green,
                                          unsigned int* blue,
                                          unsigned int* alpha) {
    unsigned long bytes = FPDFAnnot_GetAP(annot, FPDF_ANNOT_APPEARANCEMODE_NORMAL, NULL, 0);
    if (bytes <= sizeof(FPDF_WCHAR)) {
        return false;
    }

    unsigned long bufferBytes = bytes + sizeof(FPDF_WCHAR);
    std::vector<FPDF_WCHAR> wide(bufferBytes / sizeof(FPDF_WCHAR));
    unsigned long copied = FPDFAnnot_GetAP(annot, FPDF_ANNOT_APPEARANCEMODE_NORMAL,
                                           wide.data(), bufferBytes);
    if (copied == 0 || copied > bufferBytes) {
        return false;
    }

    std::vector<double> recentNumbers;
    std::string token;
    bool foundColor = false;
    size_t length = copied / sizeof(FPDF_WCHAR);
    for (size_t i = 0; i <= length; i++) {
        char value = '\0';
        if (i < length && wide[i] != 0 && wide[i] <= 0x7F) {
            value = static_cast<char>(wide[i]);
        }
        if (i == length || value == '\0' || isPdfTokenDelimiter(value)) {
            if (!token.empty()) {
                double number;
                if (parseDoubleToken(token, &number)) {
                    recentNumbers.push_back(number);
                    if (recentNumbers.size() > 8) {
                        recentNumbers.erase(recentNumbers.begin());
                    }
                } else if (updateColorFromAppearanceToken(token, recentNumbers,
                                                          red, green, blue, alpha)) {
                    foundColor = true;
                    recentNumbers.clear();
                } else {
                    recentNumbers.clear();
                }
                token.clear();
            }
        } else {
            token.push_back(value);
        }
    }
    return foundColor;
}

static bool getAnnotAppearanceColor(FPDF_ANNOTATION annot,
                                    unsigned int* red,
                                    unsigned int* green,
                                    unsigned int* blue,
                                    unsigned int* alpha) {
    int objectCount = FPDFAnnot_GetObjectCount(annot);
    for (int i = 0; i < objectCount; i++) {
        FPDF_PAGEOBJECT object = FPDFAnnot_GetObject(annot, i);
        if (object == NULL) {
            continue;
        }
        unsigned int objectRed;
        unsigned int objectGreen;
        unsigned int objectBlue;
        unsigned int objectAlpha;
        if (FPDFPageObj_GetFillColor(object, &objectRed, &objectGreen, &objectBlue, &objectAlpha)
                && objectAlpha > 0) {
            *red = objectRed;
            *green = objectGreen;
            *blue = objectBlue;
            *alpha = objectAlpha;
            return true;
        }
        if (FPDFPageObj_GetStrokeColor(object, &objectRed, &objectGreen, &objectBlue, &objectAlpha)
                && objectAlpha > 0) {
            *red = objectRed;
            *green = objectGreen;
            *blue = objectBlue;
            *alpha = objectAlpha;
            return true;
        }
    }
    return getAnnotAppearanceStreamColor(annot, red, green, blue, alpha);
}

static bool getHighlightAnnotationColor(FPDF_ANNOTATION annot,
                                        unsigned int* red,
                                        unsigned int* green,
                                        unsigned int* blue,
                                        unsigned int* alpha) {
    if (getAnnotStoredColor(annot, red, green, blue)) {
        *alpha = 255;
        return true;
    }
    if (getAnnotAppearanceColor(annot, red, green, blue, alpha)) {
        return true;
    }
    return FPDFAnnot_GetColor(annot, FPDFANNOT_COLORTYPE_Color, red, green, blue, alpha);
}

static std::string makeAnnotName() {
    static unsigned long counter = 0;
    struct timespec time;
    clock_gettime(CLOCK_REALTIME, &time);
    char buffer[96];
    snprintf(buffer, sizeof(buffer), "MJPDF-%lld-%lld-%lu",
             static_cast<long long>(time.tv_sec),
             static_cast<long long>(time.tv_nsec),
             ++counter);
    return std::string(buffer);
}

static std::vector<FPDF_WCHAR> jstringToWide(JNIEnv* env, jstring value) {
    std::vector<FPDF_WCHAR> wide;
    if (value == NULL) {
        return wide;
    }
    const jchar* chars = env->GetStringChars(value, NULL);
    if (chars == NULL) {
        return wide;
    }
    jsize length = env->GetStringLength(value);
    wide.reserve(length);
    for (jsize i = 0; i < length; i++) {
        wide.push_back(static_cast<FPDF_WCHAR>(chars[i]));
    }
    env->ReleaseStringChars(value, chars);
    return wide;
}

static std::string jstringToUtf8(JNIEnv* env, jstring value) {
    if (value == NULL) {
        return std::string();
    }
    const char* chars = env->GetStringUTFChars(value, NULL);
    if (chars == NULL) {
        return std::string();
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

static std::vector<FPDF_WCHAR> getAnnotWideString(FPDF_ANNOTATION annot, const char* key) {
    std::vector<FPDF_WCHAR> empty;
    unsigned long bytes = FPDFAnnot_GetStringValue(annot, key, NULL, 0);
    if (bytes <= sizeof(FPDF_WCHAR)) {
        return empty;
    }

    unsigned long bufferBytes = bytes + sizeof(FPDF_WCHAR);
    std::vector<FPDF_WCHAR> value(bufferBytes / sizeof(FPDF_WCHAR));
    unsigned long copied = FPDFAnnot_GetStringValue(annot, key, value.data(), bufferBytes);
    if (copied == 0 || copied > bufferBytes) {
        return empty;
    }
    value.resize(copied / sizeof(FPDF_WCHAR));
    if (!value.empty() && value.back() == 0) {
        value.pop_back();
    }
    return value;
}

static bool wideEqualsAscii(const std::vector<FPDF_WCHAR>& wide, const char* ascii) {
    size_t length = strlen(ascii);
    if (wide.size() != length) {
        return false;
    }
    for (size_t i = 0; i < length; i++) {
        if (wide[i] != static_cast<unsigned char>(ascii[i])) {
            return false;
        }
    }
    return true;
}

static bool wideEquals(const std::vector<FPDF_WCHAR>& left, const std::vector<FPDF_WCHAR>& right) {
    if (left.size() != right.size()) {
        return false;
    }
    for (size_t i = 0; i < left.size(); i++) {
        if (left[i] != right[i]) {
            return false;
        }
    }
    return true;
}

static jstring wideToJString(JNIEnv* env, const std::vector<FPDF_WCHAR>& wide) {
    if (wide.empty()) {
        return env->NewStringUTF("");
    }
    std::vector<jchar> chars(wide.size());
    for (size_t i = 0; i < wide.size(); i++) {
        chars[i] = static_cast<jchar>(wide[i]);
    }
    return env->NewString(chars.data(), chars.size());
}

typedef unsigned long (*FormFieldStringGetter)(FPDF_FORMHANDLE, FPDF_ANNOTATION, FPDF_WCHAR*, unsigned long);

static std::vector<FPDF_WCHAR> getFormFieldWideString(FormFieldStringGetter getter,
                                                      FPDF_FORMHANDLE formHandle,
                                                      FPDF_ANNOTATION annot) {
    std::vector<FPDF_WCHAR> empty;
    unsigned long bytes = getter(formHandle, annot, NULL, 0);
    if (bytes <= sizeof(FPDF_WCHAR)) {
        return empty;
    }

    unsigned long bufferBytes = bytes + sizeof(FPDF_WCHAR);
    std::vector<FPDF_WCHAR> value(bufferBytes / sizeof(FPDF_WCHAR));
    unsigned long copied = getter(formHandle, annot, value.data(), bufferBytes);
    if (copied == 0 || copied > bufferBytes) {
        return empty;
    }
    value.resize(copied / sizeof(FPDF_WCHAR));
    if (!value.empty() && value.back() == 0) {
        value.pop_back();
    }
    return value;
}

static bool isTextMarkSubtype(FPDF_ANNOTATION_SUBTYPE subtype) {
    return subtype == FPDF_ANNOT_HIGHLIGHT || subtype == FPDF_ANNOT_UNDERLINE;
}

static bool isAppHighlightAnnotation(FPDF_ANNOTATION annot) {
    if (annot == NULL || !isTextMarkSubtype(FPDFAnnot_GetSubtype(annot))) {
        return false;
    }
    std::vector<FPDF_WCHAR> group = getAnnotWideString(annot, "MJGroup");
    if (!group.empty()) {
        return true;
    }
    return wideEqualsAscii(getAnnotWideString(annot, "T"), "MJ PDF");
}

static bool isListedHighlightAnnotation(FPDF_ANNOTATION annot) {
    FPDF_ANNOTATION_SUBTYPE subtype = FPDFAnnot_GetSubtype(annot);
    return subtype == FPDF_ANNOT_HIGHLIGHT || (subtype == FPDF_ANNOT_UNDERLINE && isAppHighlightAnnotation(annot));
}

static bool isEditableHighlightAnnotation(FPDF_ANNOTATION annot, const std::vector<FPDF_WCHAR>& group) {
    if (group.empty()) {
        return annot != NULL
                && FPDFAnnot_GetSubtype(annot) == FPDF_ANNOT_HIGHLIGHT
                && getAnnotWideString(annot, "MJSearch").empty();
    }
    return isAppHighlightAnnotation(annot) && wideEquals(getAnnotWideString(annot, "MJGroup"), group);
}

static int linkedPopupIndex(FPDF_PAGE page, FPDF_ANNOTATION annot) {
    FPDF_ANNOTATION popup = FPDFAnnot_GetLinkedAnnot(annot, "Popup");
    if (popup == NULL) {
        return -1;
    }
    int index = FPDFAnnot_GetSubtype(popup) == FPDF_ANNOT_POPUP ? FPDFPage_GetAnnotIndex(page, popup) : -1;
    FPDFPage_CloseAnnot(popup);
    return index;
}

static bool setAppHighlightsHidden(FPDF_PAGE page, bool hidden) {
    if (page == NULL) {
        return false;
    }
    bool matchedAny = false;
    int annotCount = FPDFPage_GetAnnotCount(page);
    for (int i = 0; i < annotCount; i++) {
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }
        if (isAppHighlightAnnotation(annot)) {
            matchedAny = true;
            int flags = FPDFAnnot_GetFlags(annot);
            int updated = hidden ? (flags | FPDF_ANNOT_FLAG_HIDDEN)
                                 : (flags & ~FPDF_ANNOT_FLAG_HIDDEN);
            if (updated != flags) {
                FPDFAnnot_SetFlags(annot, updated);
            }
        }
        FPDFPage_CloseAnnot(annot);
    }
    return matchedAny;
}

static FS_RECTF normalizedRect(FS_RECTF rect) {
    FS_RECTF normalized;
    normalized.left = fmin(rect.left, rect.right);
    normalized.right = fmax(rect.left, rect.right);
    normalized.bottom = fmin(rect.bottom, rect.top);
    normalized.top = fmax(rect.bottom, rect.top);
    return normalized;
}

static bool rectContainsWithTolerance(FS_RECTF rect, float x, float y, float tolerance) {
    return x >= rect.left - tolerance
            && x <= rect.right + tolerance
            && y >= rect.bottom - tolerance
            && y <= rect.top + tolerance;
}

static bool isEditableFormField(FPDF_FORMHANDLE formHandle, FPDF_ANNOTATION annot) {
    int type = FPDFAnnot_GetFormFieldType(formHandle, annot);
    bool editableType = type == FPDF_FORMFIELD_TEXTFIELD
            || type == FPDF_FORMFIELD_CHECKBOX
            || type == FPDF_FORMFIELD_RADIOBUTTON;
    if (!editableType) {
        return false;
    }
    if ((FPDFAnnot_GetFormFieldFlags(formHandle, annot) & FPDF_FORMFLAG_READONLY) != 0) {
        return false;
    }
    return (FPDFAnnot_GetFlags(annot) & FPDF_ANNOT_FLAG_HIDDEN) == 0;
}

static void initLibraryIfNeed(){
    Mutex::Autolock lock(sLibraryLock);
    if(sLibraryReferenceCount == 0){
        LOGD("Init FPDF library");
        FPDF_InitLibrary();
    }
    sLibraryReferenceCount++;
}

static void destroyLibraryIfNeed(){
    Mutex::Autolock lock(sLibraryLock);
    sLibraryReferenceCount--;
    if(sLibraryReferenceCount == 0){
        LOGD("Destroy FPDF library");
        FPDF_DestroyLibrary();
    }
}

struct rgb {
    uint8_t red;
    uint8_t green;
    uint8_t blue;
};

class DocumentFile {
    public:
    FPDF_DOCUMENT pdfDocument = NULL;
    jbyte *memBuffer = NULL;
    std::set<FPDF_PAGE> pagesWithAppHighlights;
    FPDF_FORMFILLINFO formFillInfo;
    FPDF_FORMHANDLE formHandle = NULL;

    DocumentFile() { initLibraryIfNeed(); }
    ~DocumentFile();
};
DocumentFile::~DocumentFile(){
    if(formHandle != NULL){
        FPDFDOC_ExitFormFillEnvironment(formHandle);
    }
    if(pdfDocument != NULL){
        FPDF_CloseDocument(pdfDocument);
    }
    if(memBuffer != NULL){
        delete[] memBuffer;
    }

    destroyLibraryIfNeed();
}

static FPDF_FORMHANDLE ensureFormHandle(DocumentFile *doc) {
    if (doc == NULL || doc->pdfDocument == NULL) {
        return NULL;
    }
    if (doc->formHandle == NULL) {
        memset(&doc->formFillInfo, 0, sizeof(doc->formFillInfo));
        doc->formFillInfo.version = 1;
        doc->formHandle = FPDFDOC_InitFormFillEnvironment(doc->pdfDocument, &doc->formFillInfo);
    }
    return doc->formHandle;
}

template <class string_type>
inline typename string_type::value_type* WriteInto(string_type* str, size_t length_with_null) {
  str->reserve(length_with_null);
  str->resize(length_with_null - 1);
  return &((*str)[0]);
}

inline long getFileSize(int fd){
    struct stat file_state;

    if(fstat(fd, &file_state) >= 0){
        return (long)(file_state.st_size);
    }else{
        LOGE("Error getting file size");
        return 0;
    }
}

static char* getErrorDescription(const long error) {
    char* description = NULL;
    switch(error) {
        case FPDF_ERR_SUCCESS:
            asprintf(&description, "No error.");
            break;
        case FPDF_ERR_FILE:
            asprintf(&description, "File not found or could not be opened.");
            break;
        case FPDF_ERR_FORMAT:
            asprintf(&description, "File not in PDF format or corrupted.");
            break;
        case FPDF_ERR_PASSWORD:
            asprintf(&description, "Incorrect password.");
            break;
        case FPDF_ERR_SECURITY:
            asprintf(&description, "Unsupported security scheme.");
            break;
        case FPDF_ERR_PAGE:
            asprintf(&description, "Page not found or content error.");
            break;
        default:
            asprintf(&description, "Unknown error.");
    }

    return description;
}

int jniThrowException(JNIEnv* env, const char* className, const char* message) {
    jclass exClass = env->FindClass(className);
    if (exClass == NULL) {
        LOGE("Unable to find exception class %s", className);
        return -1;
    }

    if(env->ThrowNew(exClass, message ) != JNI_OK) {
        LOGE("Failed throwing '%s' '%s'", className, message);
        return -1;
    }

    return 0;
}

int jniThrowExceptionFmt(JNIEnv* env, const char* className, const char* fmt, ...) {
    va_list args;
    va_start(args, fmt);
    char msgBuf[512];
    vsnprintf(msgBuf, sizeof(msgBuf), fmt, args);
    va_end(args);
    return jniThrowException(env, className, msgBuf);
}

jobject NewLong(JNIEnv* env, jlong value) {
    jclass cls = env->FindClass("java/lang/Long");
    if (cls == NULL) {
        return NULL;
    }
    jmethodID methodID = env->GetMethodID(cls, "<init>", "(J)V");
    if (methodID == NULL) {
        return NULL;
    }
    return env->NewObject(cls, methodID, value);
}

jobject NewInteger(JNIEnv* env, jint value) {
    jclass cls = env->FindClass("java/lang/Integer");
    if (cls == NULL) {
        return NULL;
    }
    jmethodID methodID = env->GetMethodID(cls, "<init>", "(I)V");
    if (methodID == NULL) {
        return NULL;
    }
    return env->NewObject(cls, methodID, value);
}

uint16_t rgbTo565(rgb *color) {
    return ((color->red >> 3) << 11) | ((color->green >> 2) << 5) | (color->blue >> 3);
}

void rgbBitmapTo565(void *source, int sourceStride, void *dest, AndroidBitmapInfo *info) {
    rgb *srcLine;
    uint16_t *dstLine;
    int y, x;
    for (y = 0; y < info->height; y++) {
        srcLine = (rgb*) source;
        dstLine = (uint16_t*) dest;
        for (x = 0; x < info->width; x++) {
            dstLine[x] = rgbTo565(&srcLine[x]);
        }
        source = (char*) source + sourceStride;
        dest = (char*) dest + info->stride;
    }
}

extern "C" { //For JNI support

static int getBlock(void* param, unsigned long position, unsigned char* outBuffer,
        unsigned long size) {
    const int fd = reinterpret_cast<intptr_t>(param);
    unsigned long totalRead = 0;
    while (totalRead < size) {
        const ssize_t readCount = pread(fd, outBuffer + totalRead, size - totalRead,
                                        position + totalRead);
        if (readCount < 0) {
            if (errno == EINTR) {
                continue;
            }
            LOGE("Cannot read from file descriptor. Error:%d", errno);
            return 0;
        }
        if (readCount == 0) {
            LOGE("Short read: wanted %lu bytes at %lu, got %lu", size, position, totalRead);
            return 0;
        }
        totalRead += (unsigned long) readCount;
    }
    return 1;
}

JNI_FUNC(jlong, PdfiumCore, nativeOpenDocument)(JNI_ARGS, jint fd, jstring password){

    size_t fileLength = (size_t)getFileSize(fd);
    if(fileLength <= 0) {
        jniThrowException(env, "java/io/IOException",
                                    "File is empty");
        return -1;
    }

    DocumentFile *docFile = new DocumentFile();

    FPDF_FILEACCESS loader;
    loader.m_FileLen = fileLength;
    loader.m_Param = reinterpret_cast<void*>(intptr_t(fd));
    loader.m_GetBlock = &getBlock;

    const char *cpassword = NULL;
    if (password != NULL) {
        cpassword = env->GetStringUTFChars(password, NULL);
    }

    FPDF_DOCUMENT document = FPDF_LoadCustomDocument(&loader, cpassword);

    if(cpassword != NULL) {
        env->ReleaseStringUTFChars(password, cpassword);
    }

    if (!document) {
        delete docFile;

        const long errorNum = FPDF_GetLastError();
        if (errorNum == FPDF_ERR_PASSWORD) {
            jniThrowException(env, "com/shockwave/pdfium/PdfPasswordException",
                                    "Password required or incorrect password.");
        }
        else {
            char* error = getErrorDescription(errorNum);
            jniThrowExceptionFmt(env, "java/io/IOException",
                                    "cannot create document: %s", error);

            free(error);
        }

        return -1;
    }

    docFile->pdfDocument = document;

    return reinterpret_cast<jlong>(docFile);
}

JNI_FUNC(jlong, PdfiumCore, nativeOpenMemDocument)(JNI_ARGS, jbyteArray data, jstring password) {
    DocumentFile *docFile = new DocumentFile();

    const char *cpassword = NULL;
    if(password != NULL) {
        cpassword = env->GetStringUTFChars(password, NULL);
    }

    jbyte *cData = env->GetByteArrayElements(data, NULL);
    int size = (int) env->GetArrayLength(data);
    jbyte *cDataCopy = new jbyte[size];
    memcpy(cDataCopy, cData, size);
    FPDF_DOCUMENT document = FPDF_LoadMemDocument( reinterpret_cast<const void*>(cDataCopy),
                                                          size, cpassword);
    env->ReleaseByteArrayElements(data, cData, JNI_ABORT);

    if(cpassword != NULL) {
        env->ReleaseStringUTFChars(password, cpassword);
    }

    if (!document) {
        delete[] cDataCopy;
        delete docFile;

        const long errorNum = FPDF_GetLastError();
        if(errorNum == FPDF_ERR_PASSWORD) {
            jniThrowException(env, "com/shockwave/pdfium/PdfPasswordException",
                                    "Password required or incorrect password.");
        } else {
            char* error = getErrorDescription(errorNum);
            jniThrowExceptionFmt(env, "java/io/IOException",
                                    "cannot create document: %s", error);

            free(error);
        }

        return -1;
    }

    docFile->pdfDocument = document;
    docFile->memBuffer = cDataCopy;

    return reinterpret_cast<jlong>(docFile);
}

JNI_FUNC(jint, PdfiumCore, nativeGetPageCount)(JNI_ARGS, jlong documentPtr){
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(documentPtr);
    return (jint)FPDF_GetPageCount(doc->pdfDocument);
}

JNI_FUNC(void, PdfiumCore, nativeCloseDocument)(JNI_ARGS, jlong documentPtr){
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(documentPtr);
    delete doc;
}

static jboolean saveDocumentToFd(DocumentFile *doc, jint fd, int flags){
    if (doc == NULL || doc->pdfDocument == NULL || fd < 0) {
        return false;
    }

    std::vector<FPDF_PAGE> unhiddenPages;
    for (std::set<FPDF_PAGE>::const_iterator it = doc->pagesWithAppHighlights.begin();
         it != doc->pagesWithAppHighlights.end(); ++it) {
        if (*it == NULL) {
            continue;
        }
        setAppHighlightsHidden(*it, false);
        unhiddenPages.push_back(*it);
    }

    FdFileWrite writer;
    writer.fileWrite.version = 1;
    writer.fileWrite.WriteBlock = &writeBlockToFd;
    writer.fd = fd;
    jboolean saved = FPDF_SaveAsCopy(doc->pdfDocument, &writer.fileWrite, flags);

    for (std::vector<FPDF_PAGE>::const_iterator it = unhiddenPages.begin();
         it != unhiddenPages.end(); ++it) {
        setAppHighlightsHidden(*it, true);
    }

    return saved;
}

JNI_FUNC(jboolean, PdfiumCore, nativeSaveAsCopyWithFlags)(JNI_ARGS, jlong documentPtr, jint fd, jint flags){
    return saveDocumentToFd(reinterpret_cast<DocumentFile*>(documentPtr), fd, (int)flags);
}

static jlong loadPageInternal(JNIEnv *env, DocumentFile *doc, int pageIndex){
    try {
        if (doc == NULL) throw "Get page document null";

        FPDF_DOCUMENT pdfDoc = doc->pdfDocument;
        if (pdfDoc != NULL) {
            FPDF_PAGE page = FPDF_LoadPage(pdfDoc, pageIndex);
            if (page == NULL) {
                throw "Loaded page is null";
            }
            if (setAppHighlightsHidden(page, true)) {
                doc->pagesWithAppHighlights.insert(page);
            }
            return reinterpret_cast<jlong>(page);
        }
        else {
            throw "Get page pdf document null";
        }
    }
    catch(const char *msg) {
        LOGE("%s", msg);
        jniThrowException(env, "java/lang/IllegalStateException", "cannot load page");
        return -1;
    }
}

static void closePageInternal(DocumentFile *doc, jlong pagePtr) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (doc != NULL && doc->pagesWithAppHighlights.erase(page) > 0) {
        setAppHighlightsHidden(page, false);
    }
    if (doc != NULL && doc->formHandle != NULL) {
        FORM_OnBeforeClosePage(page, doc->formHandle);
    }
    FPDF_ClosePage(page);
}

JNI_FUNC(jlong, PdfiumCore, nativeLoadPage)(JNI_ARGS, jlong docPtr, jint pageIndex){
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    return loadPageInternal(env, doc, (int)pageIndex);
}

JNI_FUNC(jlongArray, PdfiumCore, nativeLoadPages)(JNI_ARGS, jlong docPtr, jint fromIndex, jint toIndex){
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);

    if(toIndex < fromIndex) return NULL;
    std::vector<jlong> pages;
    pages.reserve((size_t)(toIndex - fromIndex + 1));

    for(int i = 0; i <= (toIndex - fromIndex); i++){
        jlong page = loadPageInternal(env, doc, (int)(i + fromIndex));
        if (page == -1 || env->ExceptionCheck()) {
            return NULL;
        }
        pages.push_back(page);
    }

    jlongArray javaPages = env -> NewLongArray( (jsize)pages.size() );
    if (javaPages == NULL) {
        return NULL;
    }
    env -> SetLongArrayRegion(javaPages, 0, (jsize)pages.size(), pages.data());

    return javaPages;
}

JNI_FUNC(void, PdfiumCore, nativeClosePage)(JNI_ARGS, jlong docPtr, jlong pagePtr) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    closePageInternal(doc, pagePtr);
}

JNI_FUNC(jint, PdfiumCore, nativeGetPageWidthPixel)(JNI_ARGS, jlong pagePtr, jint dpi) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    return (jint)(FPDF_GetPageWidth(page) * dpi / 72);
}
JNI_FUNC(jint, PdfiumCore, nativeGetPageHeightPixel)(JNI_ARGS, jlong pagePtr, jint dpi) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    return (jint)(FPDF_GetPageHeight(page) * dpi / 72);
}

JNI_FUNC(jint, PdfiumCore, nativeGetPageWidthPoint)(JNI_ARGS, jlong pagePtr){
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    return (jint)FPDF_GetPageWidth(page);
}
JNI_FUNC(jint, PdfiumCore, nativeGetPageHeightPoint)(JNI_ARGS, jlong pagePtr){
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    return (jint)FPDF_GetPageHeight(page);
}

JNI_FUNC(jobject, PdfiumCore, nativeGetPageSizeByIndex)(JNI_ARGS, jlong docPtr, jint pageIndex, jint dpi){
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    if(doc == NULL) {
        LOGE("Document is null");

        jniThrowException(env, "java/lang/IllegalStateException",
                               "Document is null");
        return NULL;
    }

    double width, height;
    int result = FPDF_GetPageSizeByIndex(doc->pdfDocument, pageIndex, &width, &height);
    //LOGD("width : %.2f", width);
    //LOGD("height: %.2f", height);

    if (result == 0) {
        width = 0;
        height = 0;
    }

    jint widthInt = (jint) (width * dpi / 72);
    jint heightInt = (jint) (height * dpi / 72);

    jclass clazz = env->FindClass("com/shockwave/pdfium/util/Size");
    jmethodID constructorID = env->GetMethodID(clazz, "<init>", "(II)V");
    return env->NewObject(clazz, constructorID, widthInt, heightInt);
}

JNI_FUNC(jobject, PdfiumCore, nativeGetPageSizePointByIndex)(JNI_ARGS, jlong docPtr, jint pageIndex){
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    if(doc == NULL) {
        LOGE("Document is null");

        jniThrowException(env, "java/lang/IllegalStateException",
                               "Document is null");
        return NULL;
    }

    double width, height;
    int result = FPDF_GetPageSizeByIndex(doc->pdfDocument, pageIndex, &width, &height);
    if (result == 0) {
        width = 0;
        height = 0;
    }

    jclass clazz = env->FindClass("com/shockwave/pdfium/util/SizeF");
    jmethodID constructorID = env->GetMethodID(clazz, "<init>", "(FF)V");
    return env->NewObject(clazz, constructorID, static_cast<jfloat>(width), static_cast<jfloat>(height));
}

JNI_FUNC(jfloatArray, PdfiumCore, nativeGetPageGeometry)(JNI_ARGS, jlong pagePtr){
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (page == NULL) {
        return NULL;
    }
    FS_RECTF box;
    if (!FPDF_GetPageBoundingBox(page, &box)) {
        return NULL;
    }
    jfloat values[5];
    values[0] = box.left;
    values[1] = box.bottom;
    values[2] = box.right;
    values[3] = box.top;
    values[4] = (jfloat) FPDFPage_GetRotation(page);
    jfloatArray result = env->NewFloatArray(5);
    if (result == NULL) {
        return NULL;
    }
    env->SetFloatArrayRegion(result, 0, 5, values);
    return result;
}

static void renderPageInternal(
    FPDF_PAGE page,
    ANativeWindow_Buffer *windowBuffer,
    int startX, int startY,
    int canvasHorSize, int canvasVerSize,
    int drawSizeHor, int drawSizeVer,
    bool renderAnnot
) {

    FPDF_BITMAP pdfBitmap = FPDFBitmap_CreateEx(
        canvasHorSize,
        canvasVerSize,
        FPDFBitmap_BGRA,
        windowBuffer->bits,
        (int)(windowBuffer->stride) * 4
    );

    /*LOGD("Start X: %d", startX);
    LOGD("Start Y: %d", startY);
    LOGD("Canvas Hor: %d", canvasHorSize);
    LOGD("Canvas Ver: %d", canvasVerSize);
    LOGD("Draw Hor: %d", drawSizeHor);
    LOGD("Draw Ver: %d", drawSizeVer);*/

    if(drawSizeHor < canvasHorSize || drawSizeVer < canvasVerSize){
        FPDFBitmap_FillRect( pdfBitmap, 0, 0, canvasHorSize, canvasVerSize,
                             0x848484FF); //Gray
    }

    int baseHorSize = (canvasHorSize < drawSizeHor)? canvasHorSize : drawSizeHor;
    int baseVerSize = (canvasVerSize < drawSizeVer)? canvasVerSize : drawSizeVer;
    int baseX = (startX < 0)? 0 : startX;
    int baseY = (startY < 0)? 0 : startY;
    int flags = FPDF_REVERSE_BYTE_ORDER;

    if(renderAnnot) {
    	flags |= FPDF_ANNOT;
    }

    FPDFBitmap_FillRect( pdfBitmap, baseX, baseY, baseHorSize, baseVerSize,
                         0xFFFFFFFF); //White

    FPDF_RenderPageBitmap( pdfBitmap, page,
                           startX, startY,
                           drawSizeHor, drawSizeVer,
                           0, flags );

    FPDFBitmap_Destroy(pdfBitmap);
}

JNI_FUNC(void, PdfiumCore, nativeRenderPage)(JNI_ARGS, jlong pagePtr, jobject objSurface,
                                             jint dpi, jint startX, jint startY,
                                             jint drawSizeHor, jint drawSizeVer,
                                             jboolean renderAnnot){
    ANativeWindow *nativeWindow = ANativeWindow_fromSurface(env, objSurface);
    if(nativeWindow == NULL){
        LOGE("native window pointer null");
        return;
    }
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);

    if(page == NULL || nativeWindow == NULL){
        LOGE("Render page pointers invalid");
        return;
    }

    if(ANativeWindow_getFormat(nativeWindow) != WINDOW_FORMAT_RGBA_8888){
        LOGD("Set format to RGBA_8888");
        ANativeWindow_setBuffersGeometry( nativeWindow,
                                          ANativeWindow_getWidth(nativeWindow),
                                          ANativeWindow_getHeight(nativeWindow),
                                          WINDOW_FORMAT_RGBA_8888 );
    }

    ANativeWindow_Buffer buffer;
    int ret;
    if( (ret = ANativeWindow_lock(nativeWindow, &buffer, NULL)) != 0 ){
        LOGE("Locking native window failed: %s", strerror(ret * -1));
        return;
    }

    renderPageInternal(page, &buffer,
                       (int)startX, (int)startY,
                       buffer.width, buffer.height,
                       (int)drawSizeHor, (int)drawSizeVer,
                       (bool)renderAnnot);

    ANativeWindow_unlockAndPost(nativeWindow);
    ANativeWindow_release(nativeWindow);
}

// Added but not tested at all.
static FS_RECTF calculateContentBounds(FPDF_PAGE page) {
    float min_x = 10000, min_y = 10000, max_x = 0, max_y = 0;
    int objCount = FPDFPage_CountObjects(page);

    for (int i = 0; i < objCount; ++i) {
        FPDF_PAGEOBJECT pageObject = FPDFPage_GetObject(page, i);
        float left, bottom, right, top;
        if (FPDFPageObj_GetBounds(pageObject, &left, &bottom, &right, &top)) {
            min_x = std::min(min_x, left);
            min_y = std::min(min_y, bottom);
            max_x = std::max(max_x, right);
            max_y = std::max(max_y, top);
        }
    }

    FS_RECTF bounds = {min_x, min_y, max_x, max_y};
    return bounds;
}

/*
 * Breakdown of nativeRenderPageBitmap
 * 1. Validity Checks: Initially, the function checks for null pointers in the page and bitmap
 *    objects, which is a standard safety measure.
 *
 * 2. Bitmap Info Retrieval: It retrieves bitmap properties like width, height, and format.
 *    The function expects the bitmap format to be either RGBA_8888 or RGB_565, which are
 *    common for image handling in Android.
 *
 * 3. Locking Bitmap Pixels: Before drawing into the bitmap, it locks the pixels to prevent
 *    other processes from modifying them simultaneously.
 *
 * 4. Buffer Setup: Depending on the bitmap format, it prepares the buffer that will be used for drawing:
 *     - RGBA_8888: Directly uses the locked bitmap memory.
 *     - RGB_565  : Allocates a temporary buffer to be used for the operation, requiring a
 *                  conversion later on.
 *
 * 5. PDF Bitmap Creation: Creates an FPDF_BITMAP using FPDFBitmap_CreateEx, which is
 * directly tied to the buffer prepared earlier.
 *
 * 6. Drawing Background: Fills the entire bitmap area with a gray color if the specified
 *    drawing size is smaller than the canvas size, providing a default background.
 *
 * 7. Rendering the PDF Page: Renders the page into the bitmap using FPDF_RenderPageBitmap.
 *    If annotations are enabled, it also renders annotations with FPDF_ANNOT.
 *
 * 8. Form Handling: Initializes form handling and renders form fields onto the bitmap,
 *    which is crucial for PDFs that contain forms.
 *
 * 9. Handling RGB_565 Format: If the format was RGB_565, it converts the temporary buffer
 *    to RGB_565 format and copies it back to the bitmap.
 *
 * 10. Cleaning Up: Finally, it unlocks the bitmap pixels and cleans up resources like
 *     the temporary buffer if it was used.
 * */
JNI_FUNC(void, PdfiumCore, nativeRenderPageBitmap)(JNI_ARGS, jlong docPtr, jlong pagePtr, jobject bitmap,
                                             jint dpi, jint startX, jint startY,
                                             jint drawSizeHor, jint drawSizeVer,
                                             jboolean renderAnnot){

    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);

    if(page == NULL || bitmap == NULL){
        LOGE("Render page pointers invalid");
        return;
    }

    AndroidBitmapInfo info;
    int ret;
    if((ret = AndroidBitmap_getInfo(env, bitmap, &info)) < 0) {
        LOGE("Fetching bitmap info failed: %s", strerror(ret * -1));
        return;
    }

    int canvasHorSize = info.width;
    int canvasVerSize = info.height;

    if(info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 && info.format != ANDROID_BITMAP_FORMAT_RGB_565){
        LOGE("Bitmap format must be RGBA_8888 or RGB_565");
        return;
    }

    void *addr;
    if( (ret = AndroidBitmap_lockPixels(env, bitmap, &addr)) != 0 ){
        LOGE("Locking bitmap failed: %s", strerror(ret * -1));
        return;
    }

    double startMs = monotonicMillis();

    void *tmp;
    int format;
    int sourceStride;
    bool usesScratchBuffer = info.format == ANDROID_BITMAP_FORMAT_RGB_565;
    if (usesScratchBuffer) {
        tmp = malloc((size_t) canvasVerSize * canvasHorSize * sizeof(rgb));
        if (tmp == NULL) {
            LOGE("Scratch buffer allocation failed for %dx%d", canvasHorSize, canvasVerSize);
            AndroidBitmap_unlockPixels(env, bitmap);
            return;
        }
        sourceStride = canvasHorSize * sizeof(rgb);
        format = FPDFBitmap_BGR;
    } else {
        tmp = addr;
        sourceStride = info.stride;
        format = FPDFBitmap_BGRA;
    }

    FPDF_BITMAP pdfBitmap = FPDFBitmap_CreateEx( canvasHorSize, canvasVerSize,
                                                     format, tmp, sourceStride);
    if (pdfBitmap == NULL) {
        LOGE("FPDFBitmap_CreateEx failed for %dx%d", canvasHorSize, canvasVerSize);
        if (usesScratchBuffer) {
            free(tmp);
        }
        AndroidBitmap_unlockPixels(env, bitmap);
        return;
    }

    /*LOGD("Start X: %d", startX);
    LOGD("Start Y: %d", startY);
    LOGD("Canvas Hor: %d", canvasHorSize);
    LOGD("Canvas Ver: %d", canvasVerSize);
    LOGD("Draw Hor: %d", drawSizeHor);
    LOGD("Draw Ver: %d", drawSizeVer);*/

    if(drawSizeHor < canvasHorSize || drawSizeVer < canvasVerSize){
        FPDFBitmap_FillRect( pdfBitmap, 0, 0, canvasHorSize, canvasVerSize,
                             0x848484FF); //Gray
    }

    int baseHorSize = (canvasHorSize < drawSizeHor)? canvasHorSize : (int)drawSizeHor;
    int baseVerSize = (canvasVerSize < drawSizeVer)? canvasVerSize : (int)drawSizeVer;
    int baseX = (startX < 0)? 0 : (int)startX;
    int baseY = (startY < 0)? 0 : (int)startY;
    int flags = FPDF_REVERSE_BYTE_ORDER;

    if(renderAnnot) {
    	flags |= FPDF_ANNOT;
    }

    FPDFBitmap_FillRect( pdfBitmap, baseX, baseY, baseHorSize, baseVerSize,
                         0xFFFFFFFF); //White

    double pageStartMs = monotonicMillis();
    FPDF_RenderPageBitmap(
        pdfBitmap, page, startX, startY, (int)drawSizeHor, (int)drawSizeVer, 0, flags
    );

    double formsStartMs = monotonicMillis();
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);

    FPDF_FORMHANDLE formHandle = ensureFormHandle(doc);
    if (formHandle != NULL) {
        FPDF_FFLDraw(
            formHandle, pdfBitmap, page, startX, startY, (int)drawSizeHor, (int)drawSizeVer, 0, flags
        );
    }

    double convertStartMs = monotonicMillis();
    FPDFBitmap_Destroy(pdfBitmap);
    if (usesScratchBuffer) {
        rgbBitmapTo565(tmp, sourceStride, addr, &info);
        free(tmp);
    }

    AndroidBitmap_unlockPixels(env, bitmap);

    double endMs = monotonicMillis();
    if (timingLogsEnabled) {
        LOGD("renderPageBitmap: %dx%d in %.1f ms (page %.1f, forms %.1f, convert %.1f)",
             canvasHorSize, canvasVerSize,
             endMs - startMs,
             formsStartMs - pageStartMs,
             convertStartMs - formsStartMs,
             endMs - convertStartMs);
    }
    (void) pageStartMs;
    (void) formsStartMs;
    (void) convertStartMs;
    (void) endMs;
}

static const double kChunkBudgetMs = 3.0;

struct ChunkPauseState {
    double chunkStartMs;
    double budgetMs;
};

static FPDF_BOOL chunkNeedToPauseNow(IFSDK_PAUSE *pause) {
    ChunkPauseState *state = reinterpret_cast<ChunkPauseState*>(pause->user);
    if (state == NULL) {
        return 0;
    }
    return (monotonicMillis() - state->chunkStartMs) > state->budgetMs ? 1 : 0;
}

struct ChunkRenderContext {
    FPDF_BITMAP pdfBitmap;
    void *tmp;
    void *addr;
    int format;
    AndroidBitmapInfo info;
    int canvasHorSize;
    int canvasVerSize;
    int sourceStride;
    int startX;
    int startY;
    int drawSizeHor;
    int drawSizeVer;
    int flags;
    double startMs;
    double pageStartMs;
    double maxChunkMs;
    int chunkCount;
    int status;
    IFSDK_PAUSE pause;
    ChunkPauseState pauseState;
};

JNI_FUNC(jlong, PdfiumCore, nativeRenderChunkedStart)(JNI_ARGS, jlong docPtr, jlong pagePtr, jobject bitmap,
                                             jint startX, jint startY,
                                             jint drawSizeHor, jint drawSizeVer,
                                             jboolean renderAnnot, jint extraFlags){
    (void) docPtr;

    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);

    if(page == NULL || bitmap == NULL){
        LOGE("Render page pointers invalid");
        return 0;
    }

    AndroidBitmapInfo info;
    int ret;
    if((ret = AndroidBitmap_getInfo(env, bitmap, &info)) < 0) {
        LOGE("Fetching bitmap info failed: %s", strerror(ret * -1));
        return 0;
    }

    int canvasHorSize = info.width;
    int canvasVerSize = info.height;

    if(info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 && info.format != ANDROID_BITMAP_FORMAT_RGB_565){
        LOGE("Bitmap format must be RGBA_8888 or RGB_565");
        return 0;
    }

    void *addr;
    if( (ret = AndroidBitmap_lockPixels(env, bitmap, &addr)) != 0 ){
        LOGE("Locking bitmap failed: %s", strerror(ret * -1));
        return 0;
    }

    double startMs = monotonicMillis();

    void *tmp;
    int format;
    int sourceStride;
    if (info.format == ANDROID_BITMAP_FORMAT_RGB_565) {
        tmp = malloc((size_t) canvasVerSize * canvasHorSize * sizeof(rgb));
        if (tmp == NULL) {
            LOGE("Scratch buffer allocation failed for %dx%d", canvasHorSize, canvasVerSize);
            AndroidBitmap_unlockPixels(env, bitmap);
            return 0;
        }
        sourceStride = canvasHorSize * sizeof(rgb);
        format = FPDFBitmap_BGR;
    } else {
        tmp = addr;
        sourceStride = info.stride;
        format = FPDFBitmap_BGRA;
    }

    FPDF_BITMAP pdfBitmap = FPDFBitmap_CreateEx( canvasHorSize, canvasVerSize,
                                                     format, tmp, sourceStride);
    if (pdfBitmap == NULL) {
        LOGE("FPDFBitmap_CreateEx failed for %dx%d", canvasHorSize, canvasVerSize);
        if (info.format == ANDROID_BITMAP_FORMAT_RGB_565) {
            free(tmp);
        }
        AndroidBitmap_unlockPixels(env, bitmap);
        return 0;
    }

    if(drawSizeHor < canvasHorSize || drawSizeVer < canvasVerSize){
        FPDFBitmap_FillRect( pdfBitmap, 0, 0, canvasHorSize, canvasVerSize,
                             0x848484FF);
    }

    int baseHorSize = (canvasHorSize < drawSizeHor)? canvasHorSize : (int)drawSizeHor;
    int baseVerSize = (canvasVerSize < drawSizeVer)? canvasVerSize : (int)drawSizeVer;
    int baseX = (startX < 0)? 0 : (int)startX;
    int baseY = (startY < 0)? 0 : (int)startY;
    int flags = FPDF_REVERSE_BYTE_ORDER;

    if(renderAnnot) {
    	flags |= FPDF_ANNOT;
    }
    flags |= extraFlags;

    FPDFBitmap_FillRect( pdfBitmap, baseX, baseY, baseHorSize, baseVerSize,
                         0xFFFFFFFF);

    ChunkRenderContext *ctx = new ChunkRenderContext();
    ctx->pdfBitmap = pdfBitmap;
    ctx->tmp = (info.format == ANDROID_BITMAP_FORMAT_RGB_565) ? tmp : NULL;
    ctx->addr = addr;
    ctx->format = format;
    ctx->info = info;
    ctx->canvasHorSize = canvasHorSize;
    ctx->canvasVerSize = canvasVerSize;
    ctx->sourceStride = sourceStride;
    ctx->startX = startX;
    ctx->startY = startY;
    ctx->drawSizeHor = drawSizeHor;
    ctx->drawSizeVer = drawSizeVer;
    ctx->flags = flags;
    ctx->startMs = startMs;
    ctx->chunkCount = 1;
    ctx->pauseState.budgetMs = kChunkBudgetMs;
    ctx->pause.version = 1;
    ctx->pause.NeedToPauseNow = &chunkNeedToPauseNow;
    ctx->pause.user = &ctx->pauseState;

    ctx->pageStartMs = monotonicMillis();
    ctx->pauseState.chunkStartMs = ctx->pageStartMs;
    ctx->status = FPDF_RenderPageBitmap_Start(
        pdfBitmap, page, startX, startY, (int)drawSizeHor, (int)drawSizeVer, 0, flags, &ctx->pause
    );
    ctx->maxChunkMs = monotonicMillis() - ctx->pauseState.chunkStartMs;

    return reinterpret_cast<jlong>(ctx);
}

JNI_FUNC(jint, PdfiumCore, nativeRenderChunkedStatus)(JNI_ARGS, jlong ctxPtr){
    ChunkRenderContext *ctx = reinterpret_cast<ChunkRenderContext*>(ctxPtr);
    if (ctx == NULL) {
        return FPDF_RENDER_FAILED;
    }
    return ctx->status;
}

JNI_FUNC(jint, PdfiumCore, nativeRenderChunkedContinue)(JNI_ARGS, jlong ctxPtr, jlong pagePtr){
    ChunkRenderContext *ctx = reinterpret_cast<ChunkRenderContext*>(ctxPtr);
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (ctx == NULL || page == NULL) {
        return FPDF_RENDER_FAILED;
    }
    ctx->pauseState.chunkStartMs = monotonicMillis();
    ctx->status = FPDF_RenderPage_Continue(page, &ctx->pause);
    double chunkMs = monotonicMillis() - ctx->pauseState.chunkStartMs;
    if (chunkMs > ctx->maxChunkMs) {
        ctx->maxChunkMs = chunkMs;
    }
    ctx->chunkCount++;
    return ctx->status;
}

JNI_FUNC(void, PdfiumCore, nativeRenderChunkedClose)(JNI_ARGS, jlong ctxPtr, jlong docPtr, jlong pagePtr,
                                             jobject bitmap, jboolean drawForms,
                                             jboolean pageAlive, jboolean completed){
    ChunkRenderContext *ctx = reinterpret_cast<ChunkRenderContext*>(ctxPtr);
    if (ctx == NULL) {
        return;
    }
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);

    double formsStartMs = monotonicMillis();
    if (pageAlive && page != NULL) {
        FPDF_RenderPage_Close(page);
    }

    if (completed && drawForms && pageAlive && page != NULL) {
        DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
        FPDF_FORMHANDLE formHandle = ensureFormHandle(doc);
        if (formHandle != NULL) {
            FPDF_FFLDraw(
                formHandle, ctx->pdfBitmap, page, ctx->startX, ctx->startY,
                (int)ctx->drawSizeHor, (int)ctx->drawSizeVer, 0, ctx->flags
            );
        }
    }

    double convertStartMs = monotonicMillis();
    FPDFBitmap_Destroy(ctx->pdfBitmap);
    if (completed && ctx->tmp != NULL) {
        rgbBitmapTo565(ctx->tmp, ctx->sourceStride, ctx->addr, &ctx->info);
    }
    if (ctx->tmp != NULL) {
        free(ctx->tmp);
    }
    if (bitmap != NULL) {
        AndroidBitmap_unlockPixels(env, bitmap);
    }

    double endMs = monotonicMillis();
    if (timingLogsEnabled) {
        LOGD("renderPageBitmapChunked: %dx%d in %.1f ms (page %.1f, forms %.1f, convert %.1f, chunks %d, maxChunk %.1f)",
             ctx->canvasHorSize, ctx->canvasVerSize,
             endMs - ctx->startMs,
             formsStartMs - ctx->pageStartMs,
             convertStartMs - formsStartMs,
             endMs - convertStartMs,
             ctx->chunkCount,
             ctx->maxChunkMs);
    }

    delete ctx;
}

JNI_FUNC(void, PdfiumCore, nativeSetTimingLogsEnabled)(JNI_ARGS, jboolean enabled){
    timingLogsEnabled = enabled;
}

int mapToDisplay(int dpi, int x) {
    return x * dpi / 72;
    //return x * dpi / 72;
}

int mapToOriginal(int dpi, int y) {
    return y;
    //return 72 * y / dpi;
}

JNI_FUNC(jboolean, PdfiumCore, nativeCreateAnnotInPage)(JNI_ARGS,
    jlong pagePtr,
    jint left,
    jint right,
    jint top,
    jint bottom,
    jint dpi,
    jboolean hasPadding
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);

    if (page == NULL || !FPDFAnnot_IsSupportedSubtype(FPDF_ANNOT_HIGHLIGHT)) return false;
    FPDF_ANNOTATION annot = FPDFPage_CreateAnnot(page, FPDF_ANNOT_HIGHLIGHT);
    if (annot == NULL) return false;

    setAnnotAsciiString(annot, "MJSearch", "1");

    int red = 255, green = 0, blue = 0, alpha = 255;
    //FPDFAnnot_SetColor(annot, FPDFANNOT_COLORTYPE_InteriorColor, red, green, blue, alpha);
    FPDFAnnot_SetColor(annot, FPDFANNOT_COLORTYPE_Color, red, green, blue, alpha);

    int padding = hasPadding ? 2 : 0;

    FS_RECTF rectF;
    rectF.left = left - padding;
    rectF.top = top + padding;
    rectF.right = right + padding;
    rectF.bottom = bottom - (padding + 1);   // increase it for bottom
    FPDFAnnot_SetRect(annot, &rectF);

    /*
       // FS_QUADPOINTSF
       leftTop 		p1
       rightTop	 	p2
       leftBottom	p3
       rightBottom	p4
    */
    FS_QUADPOINTSF quadpoints;

    quadpoints.x1 = rectF.left;
    quadpoints.y1 = rectF.top;

    quadpoints.x2 = rectF.right;
    quadpoints.y2 = rectF.top;

    quadpoints.x3 = rectF.left;
    quadpoints.y3 = rectF.bottom;

    quadpoints.x4 = rectF.right;
    quadpoints.y4 = rectF.bottom;

    FPDFAnnot_AppendAttachmentPoints(annot, & quadpoints);
    FPDFPage_CloseAnnot(annot);

    return true;
}

JNI_FUNC(jboolean, PdfiumCore, nativeCreateHighlightAnnotation)(JNI_ARGS,
    jlong docPtr,
    jlong pagePtr,
    jint pageIndex,
    jobjectArray rects,
    jint red,
    jint green,
    jint blue,
    jint alpha,
    jboolean underline,
    jint inkRed,
    jint inkGreen,
    jint inkBlue,
    jstring contents,
    jstring groupKey,
    jstring creationDate,
    jstring author
) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    (void) alpha;
    if (doc == NULL || page == NULL || rects == NULL) {
        return false;
    }
    FPDF_ANNOTATION_SUBTYPE subtype = underline ? FPDF_ANNOT_UNDERLINE : FPDF_ANNOT_HIGHLIGHT;
    if (!FPDFAnnot_IsSupportedSubtype(subtype)) {
        return false;
    }
    unsigned int strokeRed = underline ? inkRed : red;
    unsigned int strokeGreen = underline ? inkGreen : green;
    unsigned int strokeBlue = underline ? inkBlue : blue;

    jsize rectCount = env->GetArrayLength(rects);
    if (rectCount <= 0) {
        return false;
    }

    bool success = true;
    bool createdAny = false;
    std::vector<int> createdIndexes;
    std::string groupName = jstringToUtf8(env, groupKey);
    if (groupName.empty()) {
        groupName = makeAnnotName();
    }

    for (jsize i = 0; i < rectCount; i++) {
        jfloatArray rectArray = static_cast<jfloatArray>(env->GetObjectArrayElement(rects, i));
        if (rectArray == NULL) {
            success = false;
            break;
        }
        if (env->GetArrayLength(rectArray) < 4) {
            env->DeleteLocalRef(rectArray);
            success = false;
            break;
        }

        jfloat values[4];
        env->GetFloatArrayRegion(rectArray, 0, 4, values);
        env->DeleteLocalRef(rectArray);
        if (env->ExceptionCheck()) {
            success = false;
            break;
        }

        FS_RECTF rect;
        rect.left = fmin(values[0], values[2]);
        rect.right = fmax(values[0], values[2]);
        rect.top = fmax(values[1], values[3]);
        rect.bottom = fmin(values[1], values[3]);
        if (rect.right <= rect.left || rect.top <= rect.bottom) {
            continue;
        }

        FPDF_ANNOTATION annot = FPDFPage_CreateAnnot(page, subtype);
        if (annot == NULL) {
            success = false;
            break;
        }

        FS_QUADPOINTSF quadpoints;
        quadpoints.x1 = rect.left;
        quadpoints.y1 = rect.top;
        quadpoints.x2 = rect.right;
        quadpoints.y2 = rect.top;
        quadpoints.x3 = rect.left;
        quadpoints.y3 = rect.bottom;
        quadpoints.x4 = rect.right;
        quadpoints.y4 = rect.bottom;
        std::string name = makeAnnotName();
        std::string colorValue = colorToHex(red, green, blue);
        bool annotSuccess = FPDFAnnot_SetRect(annot, &rect)
                && FPDFAnnot_SetColor(annot, FPDFANNOT_COLORTYPE_Color, strokeRed, strokeGreen, strokeBlue, 255)
                && FPDFAnnot_AppendAttachmentPoints(annot, &quadpoints)
                && FPDFAnnot_SetFlags(annot, FPDF_ANNOT_FLAG_PRINT | FPDF_ANNOT_FLAG_HIDDEN)
                && setAnnotWideString(env, annot, "MJQuote", contents)
                && setAnnotWideString(env, annot, "T", author)
                && setAnnotAsciiString(annot, "NM", name.c_str())
                && setAnnotAsciiString(annot, "MJGroup", groupName.c_str())
                && setAnnotAsciiString(annot, "MJColor", colorValue.c_str())
                && setAnnotWideString(env, annot, "CreationDate", creationDate);
        int annotIndex = FPDFPage_GetAnnotIndex(page, annot);
        FPDFPage_CloseAnnot(annot);
        if (!annotSuccess) {
            if (annotIndex >= 0) {
                FPDFPage_RemoveAnnot(page, annotIndex);
            }
            success = false;
            break;
        }
        if (annotIndex >= 0) {
            createdIndexes.push_back(annotIndex);
        }
        createdAny = true;
    }

    if (!createdAny) {
        success = false;
    }
    if (!success) {
        for (std::vector<int>::reverse_iterator it = createdIndexes.rbegin(); it != createdIndexes.rend(); ++it) {
            FPDFPage_RemoveAnnot(page, *it);
        }
    } else {
        doc->pagesWithAppHighlights.insert(page);
    }

    return success;
}

JNI_FUNC(jboolean, PdfiumCore, nativeAddSignatureContent)(JNI_ARGS,
    jlong docPtr,
    jlong pagePtr,
    jobjectArray strokes,
    jint red,
    jint green,
    jint blue,
    jfloat strokeWidth
) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (doc == NULL || page == NULL || strokes == NULL || strokeWidth <= 0) {
        return false;
    }

    jsize strokeCount = env->GetArrayLength(strokes);
    if (strokeCount <= 0) {
        return false;
    }

    bool success = true;
    std::vector<FPDF_PAGEOBJECT> insertedPaths;

    for (jsize i = 0; i < strokeCount; i++) {
        jfloatArray strokeArray = static_cast<jfloatArray>(env->GetObjectArrayElement(strokes, i));
        if (strokeArray == NULL) {
            success = false;
            break;
        }
        jsize length = env->GetArrayLength(strokeArray);
        if (length < 2 || (length - 2) % 6 != 0) {
            env->DeleteLocalRef(strokeArray);
            success = false;
            break;
        }
        std::vector<jfloat> values(length);
        env->GetFloatArrayRegion(strokeArray, 0, length, values.data());
        env->DeleteLocalRef(strokeArray);
        if (env->ExceptionCheck()) {
            success = false;
            break;
        }

        FPDF_PAGEOBJECT path = FPDFPageObj_CreateNewPath(values[0], values[1]);
        if (path == NULL) {
            success = false;
            break;
        }
        bool pathSuccess = true;
        for (jsize k = 2; k + 5 < length; k += 6) {
            if (!FPDFPath_BezierTo(path, values[k], values[k + 1], values[k + 2],
                                   values[k + 3], values[k + 4], values[k + 5])) {
                pathSuccess = false;
                break;
            }
        }
        pathSuccess = pathSuccess
                && FPDFPath_SetDrawMode(path, 0, true)
                && FPDFPageObj_SetStrokeColor(path, red, green, blue, 255)
                && FPDFPageObj_SetStrokeWidth(path, strokeWidth)
                && FPDFPageObj_SetLineCap(path, FPDF_LINECAP_ROUND)
                && FPDFPageObj_SetLineJoin(path, FPDF_LINEJOIN_ROUND);
        if (!pathSuccess) {
            FPDFPageObj_Destroy(path);
            success = false;
            break;
        }
        FPDFPage_InsertObject(page, path);
        insertedPaths.push_back(path);
    }

    if (success) {
        success = FPDFPage_GenerateContent(page);
    }
    if (!success && !insertedPaths.empty()) {
        for (std::vector<FPDF_PAGEOBJECT>::reverse_iterator it = insertedPaths.rbegin();
             it != insertedPaths.rend(); ++it) {
            if (FPDFPage_RemoveObject(page, *it)) {
                FPDFPageObj_Destroy(*it);
            }
        }
        FPDFPage_GenerateContent(page);
    }
    return success;
}

JNI_FUNC(jobjectArray, PdfiumCore, nativeGetHighlightAnnotations)(JNI_ARGS,
    jlong pagePtr
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    jclass hitClass = env->FindClass("com/shockwave/pdfium/PdfDocument$HighlightAnnotation");
    if (hitClass == NULL) {
        return NULL;
    }
    if (page == NULL) {
        return env->NewObjectArray(0, hitClass, NULL);
    }

    jclass rectClass = env->FindClass("android/graphics/RectF");
    if (rectClass == NULL) {
        env->DeleteLocalRef(hitClass);
        return NULL;
    }
    jmethodID rectConstructor = env->GetMethodID(rectClass, "<init>", "(FFFF)V");
    jmethodID hitConstructor = env->GetMethodID(hitClass, "<init>",
            "(ILjava/lang/String;Landroid/graphics/RectF;Ljava/lang/String;IZZLjava/lang/String;Ljava/lang/String;Z)V");
    if (rectConstructor == NULL || hitConstructor == NULL) {
        env->DeleteLocalRef(rectClass);
        env->DeleteLocalRef(hitClass);
        return NULL;
    }

    std::vector<jobject> annotations;
    int annotCount = FPDFPage_GetAnnotCount(page);
    for (int i = 0; i < annotCount; i++) {
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }
        FPDF_ANNOTATION_SUBTYPE subtype = FPDFAnnot_GetSubtype(annot);
        if (!isListedHighlightAnnotation(annot)) {
            FPDFPage_CloseAnnot(annot);
            continue;
        }

        FS_RECTF rect;
        if (!FPDFAnnot_GetRect(annot, &rect)) {
            FPDFPage_CloseAnnot(annot);
            continue;
        }
        FS_RECTF bounds = normalizedRect(rect);
        jobject rectObject = env->NewObject(rectClass, rectConstructor,
                static_cast<jfloat>(bounds.left),
                static_cast<jfloat>(bounds.top),
                static_cast<jfloat>(bounds.right),
                static_cast<jfloat>(bounds.bottom));
        if (rectObject == NULL) {
            FPDFPage_CloseAnnot(annot);
            continue;
        }

        unsigned int red = 255;
        unsigned int green = 255;
        unsigned int blue = 0;
        unsigned int alpha = 255;
        getHighlightAnnotationColor(annot, &red, &green, &blue, &alpha);
        int color = 0xFF000000
                | ((red & 0xFF) << 16)
                | ((green & 0xFF) << 8)
                | (blue & 0xFF);
        jstring groupString = wideToJString(env, getAnnotWideString(annot, "MJGroup"));
        jstring contentsString = wideToJString(env, getAnnotWideString(annot, "MJQuote"));
        jstring noteString = wideToJString(env, getAnnotWideString(annot, "Contents"));
        jstring createdString = wideToJString(env, getAnnotWideString(annot, "CreationDate"));
        jboolean appOwned = isAppHighlightAnnotation(annot);
        jboolean searchResult = !getAnnotWideString(annot, "MJSearch").empty();
        jboolean underline = subtype == FPDF_ANNOT_UNDERLINE;
        jobject hitObject = env->NewObject(hitClass, hitConstructor,
                static_cast<jint>(i), groupString, rectObject, contentsString, static_cast<jint>(color), appOwned,
                searchResult, noteString, createdString, underline);
        if (hitObject != NULL) {
            annotations.push_back(env->NewGlobalRef(hitObject));
            env->DeleteLocalRef(hitObject);
        }
        if (groupString != NULL) {
            env->DeleteLocalRef(groupString);
        }
        if (contentsString != NULL) {
            env->DeleteLocalRef(contentsString);
        }
        if (noteString != NULL) {
            env->DeleteLocalRef(noteString);
        }
        if (createdString != NULL) {
            env->DeleteLocalRef(createdString);
        }
        env->DeleteLocalRef(rectObject);
        FPDFPage_CloseAnnot(annot);
    }

    jobjectArray result = env->NewObjectArray(annotations.size(), hitClass, NULL);
    for (jsize i = 0; i < static_cast<jsize>(annotations.size()); i++) {
        env->SetObjectArrayElement(result, i, annotations[i]);
        env->DeleteGlobalRef(annotations[i]);
    }
    env->DeleteLocalRef(rectClass);
    env->DeleteLocalRef(hitClass);
    return result;
}

JNI_FUNC(jboolean, PdfiumCore, nativeSetHighlightAnnotationColor)(JNI_ARGS,
    jlong pagePtr,
    jint annotIndex,
    jstring groupKey,
    jint red,
    jint green,
    jint blue,
    jint inkRed,
    jint inkGreen,
    jint inkBlue
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (page == NULL) {
        return false;
    }

    int annotCount = FPDFPage_GetAnnotCount(page);
    std::vector<FPDF_WCHAR> group = jstringToWide(env, groupKey);
    bool updatedAny = false;
    bool success = true;
    std::string colorValue = colorToHex(red, green, blue);

    for (int i = 0; i < annotCount; i++) {
        if (group.empty() && i != annotIndex) {
            continue;
        }
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }

        bool matches = isEditableHighlightAnnotation(annot, group);
        if (matches) {
            updatedAny = true;
            FPDFAnnot_SetAP(annot, FPDF_ANNOT_APPEARANCEMODE_NORMAL, NULL);
            bool underline = FPDFAnnot_GetSubtype(annot) == FPDF_ANNOT_UNDERLINE;
            if (!FPDFAnnot_SetColor(annot, FPDFANNOT_COLORTYPE_Color,
                                    underline ? inkRed : red,
                                    underline ? inkGreen : green,
                                    underline ? inkBlue : blue, 255)
                    || !setAnnotAsciiString(annot, "MJColor", colorValue.c_str())) {
                success = false;
            }
            FPDFAnnot_SetFlags(annot, FPDFAnnot_GetFlags(annot) | FPDF_ANNOT_FLAG_PRINT);
        }
        FPDFPage_CloseAnnot(annot);

        if (group.empty() && i == annotIndex) {
            break;
        }
    }

    return updatedAny && success;
}

JNI_FUNC(jboolean, PdfiumCore, nativeSetHighlightAnnotationNote)(JNI_ARGS,
    jlong pagePtr,
    jint annotIndex,
    jstring groupKey,
    jstring note,
    jstring modifiedDate
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (page == NULL) {
        return false;
    }

    int annotCount = FPDFPage_GetAnnotCount(page);
    std::vector<FPDF_WCHAR> group = jstringToWide(env, groupKey);
    bool updatedAny = false;
    bool success = true;

    for (int i = 0; i < annotCount; i++) {
        if (group.empty() && i != annotIndex) {
            continue;
        }
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }

        bool matches = isEditableHighlightAnnotation(annot, group);
        if (matches) {
            updatedAny = true;
            if (!setAnnotWideString(env, annot, "Contents", note)
                    || !setAnnotWideString(env, annot, "M", modifiedDate)) {
                success = false;
            }
        }
        FPDFPage_CloseAnnot(annot);

        if (group.empty() && i == annotIndex) {
            break;
        }
    }

    return updatedAny && success;
}

JNI_FUNC(jboolean, PdfiumCore, nativeRemoveHighlightAnnotation)(JNI_ARGS,
    jlong pagePtr,
    jint annotIndex,
    jstring groupKey
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (page == NULL) {
        return false;
    }

    int annotCount = FPDFPage_GetAnnotCount(page);
    std::vector<FPDF_WCHAR> group = jstringToWide(env, groupKey);
    bool removedAny = false;
    bool success = true;

    for (int i = annotCount - 1; i >= 0; i--) {
        if (group.empty() && i != annotIndex) {
            continue;
        }
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }
        bool matches = isEditableHighlightAnnotation(annot, group);
        int popupIndex = matches && group.empty() ? linkedPopupIndex(page, annot) : -1;
        FPDFPage_CloseAnnot(annot);
        if (matches) {
            removedAny = true;
            if (popupIndex > i && !FPDFPage_RemoveAnnot(page, popupIndex)) {
                success = false;
            }
            if (!FPDFPage_RemoveAnnot(page, i)) {
                success = false;
            }
            if (popupIndex >= 0 && popupIndex < i && !FPDFPage_RemoveAnnot(page, popupIndex)) {
                success = false;
            }
        }

        if (group.empty() && i == annotIndex) {
            break;
        }
    }

    return removedAny && success;
}

JNI_FUNC(jboolean, PdfiumCore, nativeSetHighlightAnnotationStyle)(JNI_ARGS,
    jlong docPtr,
    jlong pagePtr,
    jstring groupKey,
    jboolean underline,
    jint inkRed,
    jint inkGreen,
    jint inkBlue
) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    std::vector<FPDF_WCHAR> group = jstringToWide(env, groupKey);
    if (doc == NULL || page == NULL || group.empty()) {
        return false;
    }
    FPDF_ANNOTATION_SUBTYPE target = underline ? FPDF_ANNOT_UNDERLINE : FPDF_ANNOT_HIGHLIGHT;
    if (!FPDFAnnot_IsSupportedSubtype(target)) {
        return false;
    }

    static const char* const copiedKeys[] = {
            "MJQuote", "T", "NM", "MJGroup", "MJColor", "CreationDate", "Contents", "M"
    };
    const size_t copiedKeyCount = sizeof(copiedKeys) / sizeof(copiedKeys[0]);

    bool matchedAny = false;
    bool success = true;
    std::vector<int> sourceIndexes;
    std::vector<int> createdIndexes;
    int annotCount = FPDFPage_GetAnnotCount(page);
    for (int i = 0; i < annotCount && success; i++) {
        FPDF_ANNOTATION source = FPDFPage_GetAnnot(page, i);
        if (source == NULL) {
            continue;
        }
        if (!isAppHighlightAnnotation(source) || !wideEquals(getAnnotWideString(source, "MJGroup"), group)) {
            FPDFPage_CloseAnnot(source);
            continue;
        }
        matchedAny = true;
        if (FPDFAnnot_GetSubtype(source) == target) {
            FPDFPage_CloseAnnot(source);
            continue;
        }

        FS_RECTF rect;
        unsigned int red = 255;
        unsigned int green = 255;
        unsigned int blue = 0;
        unsigned int alpha = 255;
        bool read = FPDFAnnot_GetRect(source, &rect)
                && getHighlightAnnotationColor(source, &red, &green, &blue, &alpha);
        std::vector<FS_QUADPOINTSF> quads;
        size_t quadCount = read ? FPDFAnnot_CountAttachmentPoints(source) : 0;
        for (size_t q = 0; q < quadCount && read; q++) {
            FS_QUADPOINTSF quad;
            if (!FPDFAnnot_GetAttachmentPoints(source, q, &quad)) {
                read = false;
            }
            quads.push_back(quad);
        }
        std::vector<std::vector<FPDF_WCHAR> > values;
        std::vector<bool> present;
        for (size_t k = 0; k < copiedKeyCount; k++) {
            present.push_back(FPDFAnnot_HasKey(source, copiedKeys[k]));
            values.push_back(getAnnotWideString(source, copiedKeys[k]));
        }
        int flags = FPDFAnnot_GetFlags(source);
        FPDFPage_CloseAnnot(source);
        if (!read || quads.empty()) {
            success = false;
            break;
        }

        FPDF_ANNOTATION created = FPDFPage_CreateAnnot(page, target);
        if (created == NULL) {
            success = false;
            break;
        }
        bool written = FPDFAnnot_SetRect(created, &rect)
                && FPDFAnnot_SetColor(created, FPDFANNOT_COLORTYPE_Color,
                                      underline ? inkRed : red,
                                      underline ? inkGreen : green,
                                      underline ? inkBlue : blue, 255)
                && FPDFAnnot_SetFlags(created, flags | FPDF_ANNOT_FLAG_PRINT | FPDF_ANNOT_FLAG_HIDDEN);
        for (size_t q = 0; q < quads.size() && written; q++) {
            written = FPDFAnnot_AppendAttachmentPoints(created, &quads[q]);
        }
        for (size_t k = 0; k < copiedKeyCount && written; k++) {
            if (present[k]) {
                written = setAnnotWideValue(created, copiedKeys[k], values[k]);
            }
        }
        int createdIndex = FPDFPage_GetAnnotIndex(page, created);
        FPDFPage_CloseAnnot(created);
        if (createdIndex >= 0) {
            createdIndexes.push_back(createdIndex);
        }
        if (!written || createdIndex < 0) {
            success = false;
            break;
        }
        sourceIndexes.push_back(i);
    }

    if (!success) {
        for (std::vector<int>::reverse_iterator it = createdIndexes.rbegin(); it != createdIndexes.rend(); ++it) {
            FPDFPage_RemoveAnnot(page, *it);
        }
        return false;
    }
    for (std::vector<int>::reverse_iterator it = sourceIndexes.rbegin(); it != sourceIndexes.rend(); ++it) {
        if (!FPDFPage_RemoveAnnot(page, *it)) {
            success = false;
        }
    }
    if (!createdIndexes.empty()) {
        doc->pagesWithAppHighlights.insert(page);
    }
    return matchedAny && success;
}

static bool getNoteAnnotationColor(FPDF_ANNOTATION annot,
                                   unsigned int* red,
                                   unsigned int* green,
                                   unsigned int* blue) {
    if (getAnnotStoredColor(annot, red, green, blue)) {
        return true;
    }
    unsigned int alpha = 255;
    if (FPDFAnnot_GetColor(annot, FPDFANNOT_COLORTYPE_Color, red, green, blue, &alpha)) {
        return true;
    }
    int objectCount = FPDFAnnot_GetObjectCount(annot);
    for (int i = 0; i < objectCount; i++) {
        FPDF_PAGEOBJECT object = FPDFAnnot_GetObject(annot, i);
        if (object == NULL || FPDFPageObj_GetType(object) != FPDF_PAGEOBJ_PATH) {
            continue;
        }
        int fillMode = FPDF_FILLMODE_NONE;
        FPDF_BOOL stroke = false;
        if (!FPDFPath_GetDrawMode(object, &fillMode, &stroke)) {
            continue;
        }
        unsigned int objectAlpha = 0;
        if (fillMode != FPDF_FILLMODE_NONE
                && FPDFPageObj_GetFillColor(object, red, green, blue, &objectAlpha) && objectAlpha > 0) {
            return true;
        }
        if (stroke && FPDFPageObj_GetStrokeColor(object, red, green, blue, &objectAlpha) && objectAlpha > 0) {
            return true;
        }
    }
    return false;
}

static bool isListedNoteAnnotation(FPDF_ANNOTATION annot) {
    FPDF_ANNOTATION_SUBTYPE subtype = FPDFAnnot_GetSubtype(annot);
    if ((FPDFAnnot_GetFlags(annot) & FPDF_ANNOT_FLAG_HIDDEN) != 0) {
        return false;
    }
    if (subtype == FPDF_ANNOT_TEXT) {
        return true;
    }
    if (subtype == FPDF_ANNOT_POPUP || subtype == FPDF_ANNOT_HIGHLIGHT || subtype == FPDF_ANNOT_WIDGET
            || subtype == FPDF_ANNOT_LINK || subtype == FPDF_ANNOT_UNKNOWN) {
        return false;
    }
    if (!getAnnotWideString(annot, "MJSearch").empty() || !getAnnotWideString(annot, "MJGroup").empty()) {
        return false;
    }
    return !getAnnotWideString(annot, "Contents").empty();
}

static bool isBlankText(const std::vector<FPDF_WCHAR>& text) {
    for (FPDF_WCHAR unit : text) {
        bool whitespace = (unit >= 0x0009 && unit <= 0x000D) || (unit >= 0x001C && unit <= 0x0020)
                || unit == 0x00A0 || unit == 0x1680 || (unit >= 0x2000 && unit <= 0x200A)
                || unit == 0x2028 || unit == 0x2029 || unit == 0x202F || unit == 0x205F || unit == 0x3000;
        if (!whitespace) {
            return false;
        }
    }
    return true;
}

static bool isFirstListedHighlightOfItsGroup(FPDF_ANNOTATION annot, std::set<std::vector<FPDF_WCHAR>>& seenGroups) {
    FS_RECTF rect;
    if (!isListedHighlightAnnotation(annot) || !FPDFAnnot_GetRect(annot, &rect)) {
        return false;
    }
    std::vector<FPDF_WCHAR> group = getAnnotWideString(annot, "MJGroup");
    return group.empty() || seenGroups.insert(group).second;
}

static bool isListedNoteWithBounds(FPDF_ANNOTATION annot) {
    FS_RECTF rect;
    return isListedNoteAnnotation(annot) && FPDFAnnot_GetRect(annot, &rect);
}

static bool pageHasListedNote(FPDF_PAGE page) {
    std::set<std::vector<FPDF_WCHAR>> seenGroups;
    int annotCount = FPDFPage_GetAnnotCount(page);
    for (int i = 0; i < annotCount; i++) {
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }
        bool listed = isFirstListedHighlightOfItsGroup(annot, seenGroups);
        listed = isListedNoteWithBounds(annot) || listed;
        bool found = listed && !isBlankText(getAnnotWideString(annot, "Contents"));
        FPDFPage_CloseAnnot(annot);
        if (found) {
            return true;
        }
    }
    return false;
}

FPDF_PAGE FPDF_LoadPageWithoutContent(FPDF_DOCUMENT document, int page_index) __attribute__((weak));

JNI_FUNC(jboolean, PdfiumCore, nativeReadsNotesWithoutPageContent)(JNI_ARGS) {
    return FPDF_LoadPageWithoutContent != NULL;
}

JNI_FUNC(jint, PdfiumCore, nativeFirstPageWithNote)(JNI_ARGS, jlong docPtr, jint fromPage, jint toPage) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    if (doc == NULL || doc->pdfDocument == NULL) {
        return -1;
    }
    FPDF_DOCUMENT pdfDoc = doc->pdfDocument;
    static bool fallbackLogged = false;
    if (FPDF_LoadPageWithoutContent == NULL && !fallbackLogged) {
        fallbackLogged = true;
        LOGE("FPDF_LoadPageWithoutContent is missing from this pdfium build, the notes search parses page content");
    }
    int pageCount = FPDF_GetPageCount(pdfDoc);
    int end = toPage < pageCount ? toPage : pageCount;
    for (int i = fromPage < 0 ? 0 : fromPage; i < end; i++) {
        FPDF_PAGE page = FPDF_LoadPageWithoutContent != NULL
                ? FPDF_LoadPageWithoutContent(pdfDoc, i)
                : FPDF_LoadPage(pdfDoc, i);
        if (page == NULL) {
            continue;
        }
        bool found = pageHasListedNote(page);
        FPDF_ClosePage(page);
        if (found) {
            return i;
        }
    }
    return -1;
}

static bool isEditableNoteAnnotation(FPDF_ANNOTATION annot, const std::vector<FPDF_WCHAR>& group) {
    if (annot == NULL || FPDFAnnot_GetSubtype(annot) != FPDF_ANNOT_TEXT) {
        return false;
    }
    if (group.empty()) {
        return true;
    }
    return wideEquals(getAnnotWideString(annot, "MJGroup"), group);
}

static int findNoteAnnotIndex(FPDF_PAGE page, jint annotIndex, const std::vector<FPDF_WCHAR>& group) {
    int annotCount = FPDFPage_GetAnnotCount(page);
    if (group.empty()) {
        if (annotIndex < 0 || annotIndex >= annotCount) {
            return -1;
        }
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, annotIndex);
        bool matches = isEditableNoteAnnotation(annot, group);
        if (annot != NULL) {
            FPDFPage_CloseAnnot(annot);
        }
        return matches ? annotIndex : -1;
    }
    for (int i = 0; i < annotCount; i++) {
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }
        bool matches = isEditableNoteAnnotation(annot, group);
        FPDFPage_CloseAnnot(annot);
        if (matches) {
            return i;
        }
    }
    return -1;
}

static void appendPoint(std::string& stream, float x, float y, const char* op) {
    char buffer[64];
    snprintf(buffer, sizeof(buffer), "%.3f %.3f %s\n", x, y, op);
    stream += buffer;
}

static void appendColor(std::string& stream, float red, float green, float blue, const char* op) {
    char buffer[64];
    snprintf(buffer, sizeof(buffer), "%.3f %.3f %.3f %s\n", red, green, blue, op);
    stream += buffer;
}

static void appendWidth(std::string& stream, float width) {
    char buffer[32];
    snprintf(buffer, sizeof(buffer), "%.3f w\n", width);
    stream += buffer;
}

static std::string buildNoteAppearance(FS_RECTF rect, unsigned int red, unsigned int green, unsigned int blue) {
    float size = fmin(rect.right - rect.left, rect.top - rect.bottom);
    float left = rect.left;
    float bottom = rect.bottom;
    float right = left + size;
    float top = bottom + size;
    float inset = size * 0.08f;
    float fold = size * 0.3f;
    float fillRed = red / 255.0f;
    float fillGreen = green / 255.0f;
    float fillBlue = blue / 255.0f;
    float edgeRed = fillRed * 0.55f;
    float edgeGreen = fillGreen * 0.55f;
    float edgeBlue = fillBlue * 0.55f;

    std::string stream;
    stream += "q\n1 j\n1 J\n";
    appendWidth(stream, size * 0.06f);
    appendColor(stream, fillRed, fillGreen, fillBlue, "rg");
    appendColor(stream, edgeRed, edgeGreen, edgeBlue, "RG");
    appendPoint(stream, left + inset, top - inset, "m");
    appendPoint(stream, right - inset, top - inset, "l");
    appendPoint(stream, right - inset, bottom + inset + fold, "l");
    appendPoint(stream, right - inset - fold, bottom + inset, "l");
    appendPoint(stream, left + inset, bottom + inset, "l");
    stream += "b\n";
    appendColor(stream, fillRed * 0.8f, fillGreen * 0.8f, fillBlue * 0.8f, "rg");
    appendPoint(stream, right - inset, bottom + inset + fold, "m");
    appendPoint(stream, right - inset - fold, bottom + inset + fold, "l");
    appendPoint(stream, right - inset - fold, bottom + inset, "l");
    stream += "b\n";
    appendWidth(stream, size * 0.05f);
    float lineLeft = left + inset + size * 0.14f;
    float lineRight = right - inset - size * 0.14f;
    for (int i = 0; i < 3; i++) {
        float y = top - inset - size * (0.22f + 0.17f * i);
        float end = i == 2 ? lineLeft + (lineRight - lineLeft) * 0.45f : lineRight;
        appendPoint(stream, lineLeft, y, "m");
        appendPoint(stream, end, y, "l");
        stream += "S\n";
    }
    stream += "Q\n";
    return stream;
}

static bool setNoteAppearance(FPDF_ANNOTATION annot, unsigned int red, unsigned int green, unsigned int blue) {
    FS_RECTF rect;
    if (!FPDFAnnot_GetRect(annot, &rect)) {
        return false;
    }
    std::string appearance = buildNoteAppearance(normalizedRect(rect), red, green, blue);
    std::vector<FPDF_WCHAR> wide;
    wide.reserve(appearance.size() + 1);
    for (std::string::const_iterator it = appearance.begin(); it != appearance.end(); ++it) {
        wide.push_back(static_cast<unsigned char>(*it));
    }
    wide.push_back(0);
    return FPDFAnnot_SetAP(annot, FPDF_ANNOT_APPEARANCEMODE_NORMAL, wide.data());
}

static bool hasAppNoteAppearance(FPDF_ANNOTATION annot) {
    return !getAnnotWideString(annot, "MJColor").empty();
}

static bool readFloatRect(JNIEnv* env, jfloatArray values, FS_RECTF* rect) {
    if (values == NULL || env->GetArrayLength(values) < 4) {
        return false;
    }
    jfloat raw[4];
    env->GetFloatArrayRegion(values, 0, 4, raw);
    if (env->ExceptionCheck()) {
        return false;
    }
    rect->left = fmin(raw[0], raw[2]);
    rect->right = fmax(raw[0], raw[2]);
    rect->top = fmax(raw[1], raw[3]);
    rect->bottom = fmin(raw[1], raw[3]);
    return rect->right > rect->left && rect->top > rect->bottom;
}

JNI_FUNC(jobjectArray, PdfiumCore, nativeGetPageNotes)(JNI_ARGS,
    jlong pagePtr
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    jclass noteClass = env->FindClass("com/shockwave/pdfium/PdfDocument$PageNote");
    if (noteClass == NULL) {
        return NULL;
    }
    if (page == NULL) {
        return env->NewObjectArray(0, noteClass, NULL);
    }
    jclass rectClass = env->FindClass("android/graphics/RectF");
    if (rectClass == NULL) {
        env->DeleteLocalRef(noteClass);
        return NULL;
    }
    jmethodID rectConstructor = env->GetMethodID(rectClass, "<init>", "(FFFF)V");
    jmethodID noteConstructor = env->GetMethodID(noteClass, "<init>",
            "(IILjava/lang/String;Landroid/graphics/RectF;ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V");
    if (rectConstructor == NULL || noteConstructor == NULL) {
        env->DeleteLocalRef(rectClass);
        env->DeleteLocalRef(noteClass);
        return NULL;
    }

    std::vector<jobject> notes;
    int annotCount = FPDFPage_GetAnnotCount(page);
    for (int i = 0; i < annotCount; i++) {
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }
        if (!isListedNoteAnnotation(annot)) {
            FPDFPage_CloseAnnot(annot);
            continue;
        }
        FS_RECTF rect;
        if (!FPDFAnnot_GetRect(annot, &rect)) {
            FPDFPage_CloseAnnot(annot);
            continue;
        }
        FS_RECTF bounds = normalizedRect(rect);
        jobject rectObject = env->NewObject(rectClass, rectConstructor,
                static_cast<jfloat>(bounds.left),
                static_cast<jfloat>(bounds.top),
                static_cast<jfloat>(bounds.right),
                static_cast<jfloat>(bounds.bottom));
        if (rectObject == NULL) {
            FPDFPage_CloseAnnot(annot);
            continue;
        }
        unsigned int red = 255;
        unsigned int green = 235;
        unsigned int blue = 59;
        getNoteAnnotationColor(annot, &red, &green, &blue);
        int color = 0xFF000000 | ((red & 0xFF) << 16) | ((green & 0xFF) << 8) | (blue & 0xFF);
        std::vector<FPDF_WCHAR> date = getAnnotWideString(annot, "M");
        if (date.empty()) {
            date = getAnnotWideString(annot, "CreationDate");
        }
        jstring groupString = wideToJString(env, getAnnotWideString(annot, "MJGroup"));
        jstring contentsString = wideToJString(env, getAnnotWideString(annot, "Contents"));
        jstring authorString = wideToJString(env, getAnnotWideString(annot, "T"));
        jstring dateString = wideToJString(env, date);
        jobject noteObject = env->NewObject(noteClass, noteConstructor,
                static_cast<jint>(i), static_cast<jint>(FPDFAnnot_GetSubtype(annot)), groupString, rectObject,
                static_cast<jint>(color), contentsString, authorString, dateString,
                static_cast<jboolean>(hasAppNoteAppearance(annot)));
        if (noteObject != NULL) {
            notes.push_back(env->NewGlobalRef(noteObject));
            env->DeleteLocalRef(noteObject);
        }
        if (groupString != NULL) {
            env->DeleteLocalRef(groupString);
        }
        if (contentsString != NULL) {
            env->DeleteLocalRef(contentsString);
        }
        if (authorString != NULL) {
            env->DeleteLocalRef(authorString);
        }
        if (dateString != NULL) {
            env->DeleteLocalRef(dateString);
        }
        env->DeleteLocalRef(rectObject);
        FPDFPage_CloseAnnot(annot);
    }

    jobjectArray result = env->NewObjectArray(notes.size(), noteClass, NULL);
    for (jsize i = 0; i < static_cast<jsize>(notes.size()); i++) {
        env->SetObjectArrayElement(result, i, notes[i]);
        env->DeleteGlobalRef(notes[i]);
    }
    env->DeleteLocalRef(rectClass);
    env->DeleteLocalRef(noteClass);
    return result;
}

JNI_FUNC(jboolean, PdfiumCore, nativeCreateNoteAnnotation)(JNI_ARGS,
    jlong pagePtr,
    jfloatArray rectValues,
    jint red,
    jint green,
    jint blue,
    jstring contents,
    jstring groupKey,
    jstring creationDate
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    FS_RECTF rect;
    if (page == NULL || !readFloatRect(env, rectValues, &rect)) {
        return false;
    }
    if (!FPDFAnnot_IsSupportedSubtype(FPDF_ANNOT_TEXT)) {
        return false;
    }
    std::string groupName = jstringToUtf8(env, groupKey);
    if (groupName.empty()) {
        groupName = makeAnnotName();
    }
    FPDF_ANNOTATION annot = FPDFPage_CreateAnnot(page, FPDF_ANNOT_TEXT);
    if (annot == NULL) {
        return false;
    }
    std::string name = makeAnnotName();
    std::string colorValue = colorToHex(red, green, blue);
    bool success = FPDFAnnot_SetRect(annot, &rect)
            && FPDFAnnot_SetColor(annot, FPDFANNOT_COLORTYPE_Color, red, green, blue, 255)
            && FPDFAnnot_SetFlags(annot, FPDF_ANNOT_FLAG_PRINT)
            && setAnnotWideString(env, annot, "Contents", contents)
            && setAnnotAsciiString(annot, "NM", name.c_str())
            && setAnnotAsciiString(annot, "MJGroup", groupName.c_str())
            && setAnnotAsciiString(annot, "MJColor", colorValue.c_str())
            && setAnnotWideString(env, annot, "CreationDate", creationDate)
            && setAnnotWideString(env, annot, "M", creationDate)
            && setNoteAppearance(annot, red, green, blue);
    int annotIndex = FPDFPage_GetAnnotIndex(page, annot);
    FPDFPage_CloseAnnot(annot);
    if (!success && annotIndex >= 0) {
        FPDFPage_RemoveAnnot(page, annotIndex);
    }
    return success;
}

JNI_FUNC(jboolean, PdfiumCore, nativeSetNoteAnnotationRect)(JNI_ARGS,
    jlong pagePtr,
    jint annotIndex,
    jstring groupKey,
    jfloatArray rectValues
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    FS_RECTF rect;
    if (page == NULL || !readFloatRect(env, rectValues, &rect)) {
        return false;
    }
    int index = findNoteAnnotIndex(page, annotIndex, jstringToWide(env, groupKey));
    if (index < 0) {
        return false;
    }
    FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, index);
    if (annot == NULL) {
        return false;
    }
    bool success = FPDFAnnot_SetRect(annot, &rect);
    if (success && hasAppNoteAppearance(annot)) {
        unsigned int red = 255;
        unsigned int green = 235;
        unsigned int blue = 59;
        getAnnotStoredColor(annot, &red, &green, &blue);
        success = setNoteAppearance(annot, red, green, blue);
    }
    FPDFPage_CloseAnnot(annot);
    return success;
}

JNI_FUNC(jboolean, PdfiumCore, nativeSetNoteAnnotationHidden)(JNI_ARGS,
    jlong pagePtr,
    jint annotIndex,
    jstring groupKey,
    jboolean hidden
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (page == NULL) {
        return false;
    }
    int index = findNoteAnnotIndex(page, annotIndex, jstringToWide(env, groupKey));
    if (index < 0) {
        return false;
    }
    FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, index);
    if (annot == NULL) {
        return false;
    }
    int flags = FPDFAnnot_GetFlags(annot);
    int updated = hidden ? (flags | FPDF_ANNOT_FLAG_HIDDEN) : (flags & ~FPDF_ANNOT_FLAG_HIDDEN);
    bool success = updated == flags || FPDFAnnot_SetFlags(annot, updated);
    FPDFPage_CloseAnnot(annot);
    return success;
}

JNI_FUNC(jboolean, PdfiumCore, nativeSetNoteAnnotationColor)(JNI_ARGS,
    jlong pagePtr,
    jint annotIndex,
    jstring groupKey,
    jint red,
    jint green,
    jint blue
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (page == NULL) {
        return false;
    }
    int index = findNoteAnnotIndex(page, annotIndex, jstringToWide(env, groupKey));
    if (index < 0) {
        return false;
    }
    FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, index);
    if (annot == NULL) {
        return false;
    }
    std::string colorValue = colorToHex(red, green, blue);
    FPDFAnnot_SetAP(annot, FPDF_ANNOT_APPEARANCEMODE_NORMAL, NULL);
    bool success = FPDFAnnot_SetColor(annot, FPDFANNOT_COLORTYPE_Color, red, green, blue, 255)
            && setAnnotAsciiString(annot, "MJColor", colorValue.c_str())
            && setNoteAppearance(annot, red, green, blue);
    FPDFPage_CloseAnnot(annot);
    return success;
}

JNI_FUNC(jboolean, PdfiumCore, nativeSetNoteAnnotationText)(JNI_ARGS,
    jlong pagePtr,
    jint annotIndex,
    jstring groupKey,
    jstring text,
    jstring modifiedDate
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (page == NULL) {
        return false;
    }
    int index = findNoteAnnotIndex(page, annotIndex, jstringToWide(env, groupKey));
    if (index < 0) {
        return false;
    }
    FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, index);
    if (annot == NULL) {
        return false;
    }
    bool success = setAnnotWideString(env, annot, "Contents", text)
            && setAnnotWideString(env, annot, "M", modifiedDate);
    FPDFPage_CloseAnnot(annot);
    return success;
}

JNI_FUNC(jboolean, PdfiumCore, nativeRemoveNoteAnnotation)(JNI_ARGS,
    jlong pagePtr,
    jint annotIndex,
    jstring groupKey
) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (page == NULL) {
        return false;
    }
    int index = findNoteAnnotIndex(page, annotIndex, jstringToWide(env, groupKey));
    if (index < 0) {
        return false;
    }
    FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, index);
    if (annot == NULL) {
        return false;
    }
    int popupIndex = linkedPopupIndex(page, annot);
    FPDFPage_CloseAnnot(annot);
    bool success = true;
    if (popupIndex > index && !FPDFPage_RemoveAnnot(page, popupIndex)) {
        success = false;
    }
    if (!FPDFPage_RemoveAnnot(page, index)) {
        success = false;
    }
    if (popupIndex >= 0 && popupIndex < index && !FPDFPage_RemoveAnnot(page, popupIndex)) {
        success = false;
    }
    return success;
}

static jobject buildFormFieldObject(JNIEnv* env, FPDF_FORMHANDLE formHandle,
                                    FPDF_PAGE page, FPDF_ANNOTATION annot) {
    int annotIndex = FPDFPage_GetAnnotIndex(page, annot);
    if (annotIndex < 0) {
        return NULL;
    }
    int fieldType = FPDFAnnot_GetFormFieldType(formHandle, annot);
    int fieldFlags = FPDFAnnot_GetFormFieldFlags(formHandle, annot);
    jboolean checked = FPDFAnnot_IsChecked(formHandle, annot);
    jstring nameString = wideToJString(env,
            getFormFieldWideString(&FPDFAnnot_GetFormFieldName, formHandle, annot));
    jstring alternateNameString = wideToJString(env,
            getFormFieldWideString(&FPDFAnnot_GetFormFieldAlternateName, formHandle, annot));
    jstring valueString = wideToJString(env,
            getFormFieldWideString(&FPDFAnnot_GetFormFieldValue, formHandle, annot));

    jobject fieldObject = NULL;
    jclass fieldClass = env->FindClass("com/shockwave/pdfium/PdfDocument$FormField");
    if (fieldClass != NULL) {
        jmethodID fieldConstructor = env->GetMethodID(fieldClass, "<init>",
                "(IIILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V");
        if (fieldConstructor != NULL) {
            fieldObject = env->NewObject(fieldClass, fieldConstructor,
                    static_cast<jint>(annotIndex),
                    static_cast<jint>(fieldType),
                    static_cast<jint>(fieldFlags),
                    nameString,
                    alternateNameString,
                    valueString,
                    checked);
        }
        env->DeleteLocalRef(fieldClass);
    }
    if (nameString != NULL) {
        env->DeleteLocalRef(nameString);
    }
    if (alternateNameString != NULL) {
        env->DeleteLocalRef(alternateNameString);
    }
    if (valueString != NULL) {
        env->DeleteLocalRef(valueString);
    }
    return fieldObject;
}

static FPDF_ANNOTATION findEditableFieldNear(FPDF_FORMHANDLE formHandle, FPDF_PAGE page,
                                             float x, float y, float tolerance) {
    FPDF_ANNOTATION best = NULL;
    float bestDistance = 0;
    int annotCount = FPDFPage_GetAnnotCount(page);
    for (int i = 0; i < annotCount; i++) {
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }
        FS_RECTF rect;
        bool withinReach = FPDFAnnot_GetSubtype(annot) == FPDF_ANNOT_WIDGET
                && isEditableFormField(formHandle, annot)
                && FPDFAnnot_GetRect(annot, &rect)
                && rectContainsWithTolerance(normalizedRect(rect), x, y, tolerance);
        if (withinReach) {
            FS_RECTF bounds = normalizedRect(rect);
            float dx = (bounds.left + bounds.right) / 2 - x;
            float dy = (bounds.top + bounds.bottom) / 2 - y;
            float distance = dx * dx + dy * dy;
            if (best == NULL || distance < bestDistance) {
                if (best != NULL) {
                    FPDFPage_CloseAnnot(best);
                }
                best = annot;
                bestDistance = distance;
                continue;
            }
        }
        FPDFPage_CloseAnnot(annot);
    }
    return best;
}

JNI_FUNC(jobject, PdfiumCore, nativeGetFormFieldAtPoint)(JNI_ARGS,
    jlong docPtr,
    jlong pagePtr,
    jfloat x,
    jfloat y,
    jfloat tolerance
) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    FPDF_FORMHANDLE formHandle = ensureFormHandle(doc);
    if (page == NULL || formHandle == NULL) {
        return NULL;
    }

    FS_POINTF point;
    point.x = x;
    point.y = y;
    FPDF_ANNOTATION annot = FPDFAnnot_GetFormFieldAtPoint(formHandle, page, &point);
    if (annot == NULL && tolerance > 0) {
        annot = findEditableFieldNear(formHandle, page, x, y, tolerance);
    }
    if (annot == NULL) {
        return NULL;
    }

    jobject fieldObject = buildFormFieldObject(env, formHandle, page, annot);
    FPDFPage_CloseAnnot(annot);
    return fieldObject;
}

static FPDF_ANNOTATION getWidgetAnnot(FPDF_PAGE page, int annotIndex) {
    FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, annotIndex);
    if (annot == NULL) {
        return NULL;
    }
    if (FPDFAnnot_GetSubtype(annot) != FPDF_ANNOT_WIDGET) {
        FPDFPage_CloseAnnot(annot);
        return NULL;
    }
    return annot;
}

JNI_FUNC(jobject, PdfiumCore, nativeGetFormFieldByIndex)(JNI_ARGS,
    jlong docPtr,
    jlong pagePtr,
    jint annotIndex
) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    FPDF_FORMHANDLE formHandle = ensureFormHandle(doc);
    if (page == NULL || formHandle == NULL) {
        return NULL;
    }

    FPDF_ANNOTATION annot = getWidgetAnnot(page, annotIndex);
    if (annot == NULL) {
        return NULL;
    }
    jobject fieldObject = buildFormFieldObject(env, formHandle, page, annot);
    FPDFPage_CloseAnnot(annot);
    return fieldObject;
}

JNI_FUNC(jfloatArray, PdfiumCore, nativeGetFormFieldRects)(JNI_ARGS,
    jlong docPtr,
    jlong pagePtr
) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    FPDF_FORMHANDLE formHandle = ensureFormHandle(doc);
    if (page == NULL || formHandle == NULL) {
        return env->NewFloatArray(0);
    }

    std::vector<jfloat> values;
    int annotCount = FPDFPage_GetAnnotCount(page);
    for (int i = 0; i < annotCount; i++) {
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }
        FS_RECTF rect;
        if (FPDFAnnot_GetSubtype(annot) == FPDF_ANNOT_WIDGET
                && isEditableFormField(formHandle, annot)
                && FPDFAnnot_GetRect(annot, &rect)) {
            FS_RECTF bounds = normalizedRect(rect);
            values.push_back(bounds.left);
            values.push_back(bounds.bottom);
            values.push_back(bounds.right);
            values.push_back(bounds.top);
        }
        FPDFPage_CloseAnnot(annot);
    }

    jfloatArray result = env->NewFloatArray(values.size());
    if (result != NULL && !values.empty()) {
        env->SetFloatArrayRegion(result, 0, values.size(), values.data());
    }
    return result;
}

static const int kMaxImageFormDepth = 16;
static const size_t kMaxImageRegions = 1024;
static const size_t kMaxPageItems = 20000;
static const float kClipTolerance = 0.01f;
static const double kMaxAlphaCheckPixels = 4000000.0;
static const float kTextCoverShare = 0.1f;

struct UserBox {
    float left;
    float bottom;
    float right;
    float top;
};

struct UserPoint {
    float x;
    float y;
};

struct ClipPolygon {
    std::vector<UserPoint> points;
    bool simple;
};

struct PageItem {
    bool image;
    UserBox box;
    float quad[8];
    FPDF_PAGEOBJECT object;
    FS_MATRIX matrix;
    bool topLevel;
};

static FS_MATRIX concatMatrix(const FS_MATRIX& inner, const FS_MATRIX& outer) {
    FS_MATRIX result;
    result.a = inner.a * outer.a + inner.b * outer.c;
    result.b = inner.a * outer.b + inner.b * outer.d;
    result.c = inner.c * outer.a + inner.d * outer.c;
    result.d = inner.c * outer.b + inner.d * outer.d;
    result.e = inner.e * outer.a + inner.f * outer.c + outer.e;
    result.f = inner.e * outer.b + inner.f * outer.d + outer.f;
    return result;
}

static void transformPoint(const FS_MATRIX& m, float x, float y, float* outX, float* outY) {
    *outX = m.a * x + m.c * y + m.e;
    *outY = m.b * x + m.d * y + m.f;
}

static bool intersectBox(UserBox* box, const UserBox& other) {
    box->left = std::max(box->left, other.left);
    box->bottom = std::max(box->bottom, other.bottom);
    box->right = std::min(box->right, other.right);
    box->top = std::min(box->top, other.top);
    return box->left < box->right && box->bottom < box->top;
}

static float boxArea(const UserBox& box) {
    if (!(box.right > box.left) || !(box.top > box.bottom)) {
        return 0;
    }
    return (box.right - box.left) * (box.top - box.bottom);
}

static UserBox pointsBox(const float* xy, int count) {
    UserBox box = {xy[0], xy[1], xy[0], xy[1]};
    for (int i = 1; i < count; i++) {
        box.left = std::min(box.left, xy[i * 2]);
        box.bottom = std::min(box.bottom, xy[i * 2 + 1]);
        box.right = std::max(box.right, xy[i * 2]);
        box.top = std::max(box.top, xy[i * 2 + 1]);
    }
    return box;
}

static void appendObjectClip(FPDF_PAGEOBJECT object, const FS_MATRIX& toPage, std::vector<ClipPolygon>& clips) {
    FPDF_CLIPPATH clip = FPDFPageObj_GetClipPath(object);
    if (clip == NULL) {
        return;
    }
    int pathCount = FPDFClipPath_CountPaths(clip);
    for (int p = 0; p < pathCount; p++) {
        int segmentCount = FPDFClipPath_CountPathSegments(clip, p);
        ClipPolygon polygon;
        polygon.simple = true;
        for (int s = 0; s < segmentCount; s++) {
            FPDF_PATHSEGMENT segment = FPDFClipPath_GetPathSegment(clip, p, s);
            float x;
            float y;
            if (segment == NULL || !FPDFPathSegment_GetPoint(segment, &x, &y)) {
                polygon.simple = false;
                continue;
            }
            int type = FPDFPathSegment_GetType(segment);
            if (type == FPDF_SEGMENT_BEZIERTO || type == FPDF_SEGMENT_UNKNOWN
                    || (type == FPDF_SEGMENT_MOVETO && s > 0)) {
                polygon.simple = false;
            }
            UserPoint point;
            transformPoint(toPage, x, y, &point.x, &point.y);
            polygon.points.push_back(point);
        }
        if (!polygon.points.empty()) {
            clips.push_back(polygon);
        }
    }
}

static std::vector<UserPoint> distinctCorners(const ClipPolygon& polygon) {
    std::vector<UserPoint> corners = polygon.points;
    if (corners.size() > 1) {
        const UserPoint& first = corners.front();
        const UserPoint& last = corners.back();
        if (fabsf(first.x - last.x) <= kClipTolerance && fabsf(first.y - last.y) <= kClipTolerance) {
            corners.pop_back();
        }
    }
    return corners;
}

static bool isAxisAlignedRect(const std::vector<UserPoint>& corners) {
    if (corners.size() != 4) {
        return false;
    }
    for (size_t i = 0; i < 4; i++) {
        const UserPoint& a = corners[i];
        const UserPoint& b = corners[(i + 1) % 4];
        if (fabsf(a.x - b.x) > kClipTolerance && fabsf(a.y - b.y) > kClipTolerance) {
            return false;
        }
    }
    return true;
}

static bool convexContains(const std::vector<UserPoint>& corners, const float* quad) {
    size_t n = corners.size();
    if (n < 3) {
        return false;
    }
    float sign = 0;
    for (size_t i = 0; i < n; i++) {
        const UserPoint& a = corners[i];
        const UserPoint& b = corners[(i + 1) % n];
        for (int c = 0; c < 4; c++) {
            float cross = (b.x - a.x) * (quad[c * 2 + 1] - a.y) - (b.y - a.y) * (quad[c * 2] - a.x);
            if (fabsf(cross) <= kClipTolerance) {
                continue;
            }
            if (sign == 0) {
                sign = cross > 0 ? 1 : -1;
            } else if ((cross > 0 ? 1 : -1) != sign) {
                return false;
            }
        }
    }
    return true;
}

static bool applyClips(const std::vector<ClipPolygon>& clips, const float* quad, UserBox* box) {
    for (const ClipPolygon& polygon : clips) {
        std::vector<UserPoint> corners = distinctCorners(polygon);
        std::vector<float> xy;
        for (const UserPoint& point : corners) {
            xy.push_back(point.x);
            xy.push_back(point.y);
        }
        if (xy.empty()) {
            continue;
        }
        if (polygon.simple && isAxisAlignedRect(corners)) {
            if (!intersectBox(box, pointsBox(xy.data(), (int)corners.size()))) {
                return false;
            }
            continue;
        }
        if (!polygon.simple || !convexContains(corners, quad)) {
            return false;
        }
    }
    return true;
}

static bool isColorImage(FPDF_PAGEOBJECT object, FPDF_PAGE page) {
    FPDF_IMAGEOBJ_METADATA metadata;
    if (!FPDFImageObj_GetImageMetadata(object, page, &metadata)) {
        return false;
    }
    return metadata.bits_per_pixel != 1;
}

static bool hasTransparentPixels(FPDF_DOCUMENT document, FPDF_PAGE page, FPDF_PAGEOBJECT object,
                                 const FS_MATRIX& matrix, const UserBox* visible) {
    if (fabsf(matrix.b) > kClipTolerance || fabsf(matrix.c) > kClipTolerance) {
        return false;
    }
    double width = ceil(fabs((double)matrix.a));
    double height = ceil(fabs((double)matrix.d));
    if (width < 4 || height < 4 || width * height > kMaxAlphaCheckPixels) {
        return false;
    }
    FPDF_BITMAP bitmap = FPDFImageObj_GetRenderedBitmap(document, page, object);
    if (bitmap == NULL) {
        return false;
    }
    bool transparent = false;
    int bitmapWidth = FPDFBitmap_GetWidth(bitmap);
    int bitmapHeight = FPDFBitmap_GetHeight(bitmap);
    int stride = FPDFBitmap_GetStride(bitmap);
    const unsigned char* buffer = static_cast<const unsigned char*>(FPDFBitmap_GetBuffer(bitmap));
    if (FPDFBitmap_GetFormat(bitmap) == FPDFBitmap_BGRA && buffer != NULL
            && bitmapWidth > 2 && bitmapHeight > 2) {
        float minX = matrix.e + std::min(matrix.a, 0.0f);
        float minY = matrix.f + std::min(matrix.d, 0.0f);
        long total = 0;
        long clear = 0;
        for (int y = 1; y < bitmapHeight - 1; y++) {
            const unsigned char* row = buffer + (size_t)y * stride;
            float pageY = minY + (bitmapHeight - y - 0.5f);
            for (int x = 1; x < bitmapWidth - 1; x++) {
                float pageX = minX + x + 0.5f;
                if (visible != NULL && (pageX < visible->left + 1 || pageX > visible->right - 1
                        || pageY < visible->bottom + 1 || pageY > visible->top - 1)) {
                    continue;
                }
                total++;
                if (row[x * 4 + 3] < 128) {
                    clear++;
                }
            }
        }
        transparent = total > 0 && clear * 100 > total;
    }
    FPDFBitmap_Destroy(bitmap);
    return transparent;
}

static void collectPageItems(FPDF_PAGE page, FPDF_PAGEOBJECT form, const FS_MATRIX& toPage,
                             const std::vector<ClipPolygon>& inheritedClips, bool insideTransparency,
                             int depth, std::vector<PageItem>& items, size_t* imageCount) {
    int count = form == NULL ? FPDFPage_CountObjects(page) : FPDFFormObj_CountObjects(form);
    for (int i = 0; i < count; i++) {
        if (items.size() >= kMaxPageItems || *imageCount >= kMaxImageRegions) {
            return;
        }
        FPDF_PAGEOBJECT object = form == NULL ? FPDFPage_GetObject(page, i)
                                              : FPDFFormObj_GetObject(form, (unsigned long)i);
        if (object == NULL) {
            continue;
        }
        int type = FPDFPageObj_GetType(object);
        if (type != FPDF_PAGEOBJ_IMAGE && type != FPDF_PAGEOBJ_FORM && type != FPDF_PAGEOBJ_TEXT) {
            continue;
        }
        if (type == FPDF_PAGEOBJ_TEXT) {
            float left;
            float bottom;
            float right;
            float top;
            if (!FPDFPageObj_GetBounds(object, &left, &bottom, &right, &top)) {
                continue;
            }
            PageItem item = {};
            item.image = false;
            float corners[8] = {left, bottom, right, bottom, right, top, left, top};
            for (int c = 0; c < 4; c++) {
                transformPoint(toPage, corners[c * 2], corners[c * 2 + 1], &item.quad[c * 2], &item.quad[c * 2 + 1]);
            }
            item.box = pointsBox(item.quad, 4);
            items.push_back(item);
            continue;
        }
        FS_MATRIX matrix;
        if (!FPDFPageObj_GetMatrix(object, &matrix)) {
            continue;
        }
        std::vector<ClipPolygon> clips = inheritedClips;
        appendObjectClip(object, toPage, clips);
        FS_MATRIX objectToPage = concatMatrix(matrix, toPage);
        bool transparent = insideTransparency || FPDFPageObj_HasTransparency(object);
        if (type == FPDF_PAGEOBJ_FORM) {
            if (depth < kMaxImageFormDepth) {
                collectPageItems(page, object, objectToPage, clips, transparent, depth + 1, items, imageCount);
            }
            continue;
        }
        if (transparent || !isColorImage(object, page)) {
            continue;
        }
        PageItem item = {};
        item.image = true;
        item.object = object;
        item.matrix = matrix;
        item.topLevel = depth == 0;
        static const float unitCorners[4][2] = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        for (int c = 0; c < 4; c++) {
            transformPoint(objectToPage, unitCorners[c][0], unitCorners[c][1], &item.quad[c * 2], &item.quad[c * 2 + 1]);
        }
        item.box = pointsBox(item.quad, 4);
        if (!applyClips(clips, item.quad, &item.box)) {
            continue;
        }
        items.push_back(item);
        (*imageCount)++;
    }
}

static bool coveredByLaterText(const std::vector<PageItem>& items, size_t imageIndex) {
    const UserBox& image = items[imageIndex].box;
    float limit = boxArea(image) * kTextCoverShare;
    if (limit <= 0) {
        return false;
    }
    float covered = 0;
    for (size_t j = imageIndex + 1; j < items.size(); j++) {
        if (items[j].image) {
            continue;
        }
        UserBox overlap = items[j].box;
        if (!intersectBox(&overlap, image)) {
            continue;
        }
        covered += boxArea(overlap);
        if (covered >= limit) {
            return true;
        }
    }
    return false;
}

JNI_FUNC(jfloatArray, PdfiumCore, nativeGetPageImageRegions)(JNI_ARGS, jlong docPtr, jlong pagePtr) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (doc == NULL || page == NULL) {
        return env->NewFloatArray(0);
    }
    std::vector<PageItem> items;
    size_t imageCount = 0;
    FS_MATRIX identity = {1, 0, 0, 1, 0, 0};
    std::vector<ClipPolygon> noClips;
    collectPageItems(page, NULL, identity, noClips, false, 0, items, &imageCount);
    std::vector<jfloat> values;
    for (size_t i = 0; i < items.size(); i++) {
        const PageItem& item = items[i];
        if (!item.image || coveredByLaterText(items, i)
                || hasTransparentPixels(doc->pdfDocument, page, item.object, item.matrix,
                                        item.topLevel ? &item.box : NULL)) {
            continue;
        }
        values.insert(values.end(), item.quad, item.quad + 8);
        values.push_back(item.box.left);
        values.push_back(item.box.bottom);
        values.push_back(item.box.right);
        values.push_back(item.box.top);
    }
    jfloatArray result = env->NewFloatArray(values.size());
    if (result != NULL && !values.empty()) {
        env->SetFloatArrayRegion(result, 0, values.size(), values.data());
    }
    return result;
}

static bool isAnnotChecked(FPDF_FORMHANDLE formHandle, FPDF_ANNOTATION annot) {
    return FPDFAnnot_IsChecked(formHandle, annot) != 0;
}

static bool toggleByFocusAndSpace(FPDF_FORMHANDLE formHandle, FPDF_PAGE page, FPDF_ANNOTATION annot) {
    if (!FORM_SetFocusedAnnot(formHandle, annot)) {
        LOGE("toggleByFocusAndSpace: FORM_SetFocusedAnnot failed");
        return false;
    }
    FORM_OnChar(formHandle, page, ' ', 0);
    FORM_ForceToKillFocus(formHandle);
    return true;
}

static bool toggleByClick(FPDF_FORMHANDLE formHandle, FPDF_PAGE page, FPDF_ANNOTATION annot) {
    FS_RECTF rect;
    if (!FPDFAnnot_GetRect(annot, &rect)) {
        LOGE("toggleByClick: FPDFAnnot_GetRect failed");
        return false;
    }
    double centerX = (rect.left + rect.right) / 2.0;
    double centerY = (rect.top + rect.bottom) / 2.0;
    if (!FORM_OnLButtonDown(formHandle, page, 0, centerX, centerY)) {
        LOGE("toggleByClick: FORM_OnLButtonDown not handled at (%f, %f)", centerX, centerY);
    }
    FORM_OnLButtonUp(formHandle, page, 0, centerX, centerY);
    FORM_ForceToKillFocus(formHandle);
    return true;
}

JNI_FUNC(jboolean, PdfiumCore, nativeSetFormFieldText)(JNI_ARGS,
    jlong docPtr,
    jlong pagePtr,
    jint annotIndex,
    jstring text
) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    FPDF_FORMHANDLE formHandle = ensureFormHandle(doc);
    if (page == NULL || formHandle == NULL) {
        return false;
    }

    FPDF_ANNOTATION annot = getWidgetAnnot(page, annotIndex);
    if (annot == NULL) {
        return false;
    }

    std::vector<FPDF_WCHAR> wideText = jstringToWide(env, text);
    wideText.push_back(0);

    FORM_OnAfterLoadPage(page, formHandle);
    FORM_ForceToKillFocus(formHandle);
    bool focused = FORM_SetFocusedAnnot(formHandle, annot);
    if (focused) {
        FORM_SelectAllText(formHandle, page);
        FORM_ReplaceSelection(formHandle, page, wideText.data());
        FORM_ForceToKillFocus(formHandle);
    } else {
        LOGE("nativeSetFormFieldText: FORM_SetFocusedAnnot failed for annot %d", annotIndex);
    }
    FPDFPage_CloseAnnot(annot);
    return focused;
}

JNI_FUNC(jboolean, PdfiumCore, nativeSetFormFieldChecked)(JNI_ARGS,
    jlong docPtr,
    jlong pagePtr,
    jint annotIndex,
    jboolean checked
) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    FPDF_FORMHANDLE formHandle = ensureFormHandle(doc);
    if (page == NULL || formHandle == NULL) {
        return false;
    }

    FPDF_ANNOTATION annot = getWidgetAnnot(page, annotIndex);
    if (annot == NULL) {
        return false;
    }

    bool wantChecked = checked;
    if (isAnnotChecked(formHandle, annot) == wantChecked) {
        FPDFPage_CloseAnnot(annot);
        return true;
    }

    FORM_OnAfterLoadPage(page, formHandle);
    FORM_ForceToKillFocus(formHandle);

    toggleByFocusAndSpace(formHandle, page, annot);
    if (isAnnotChecked(formHandle, annot) != wantChecked) {
        LOGE("nativeSetFormFieldChecked: focus+space had no effect on annot %d, trying click", annotIndex);
        toggleByClick(formHandle, page, annot);
    }

    jboolean result = isAnnotChecked(formHandle, annot) == wantChecked;
    if (!result) {
        LOGE("nativeSetFormFieldChecked: annot %d stuck at %d, wanted %d (type %d, flags 0x%x)",
             annotIndex,
             isAnnotChecked(formHandle, annot),
             wantChecked,
             FPDFAnnot_GetFormFieldType(formHandle, annot),
             FPDFAnnot_GetFormFieldFlags(formHandle, annot));
    }
    FPDFPage_CloseAnnot(annot);
    return result;
}

JNI_FUNC(jint, PdfiumCore, nativeClearSearchResultAnnot)(JNI_ARGS, jlong pagePtr, jint pageIndex) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (page == NULL) {
        return 0;
    }

    int removed = 0;
    int annotCount = FPDFPage_GetAnnotCount(page);
    for (int i = annotCount - 1; i >= 0; i--) {
        FPDF_ANNOTATION annot = FPDFPage_GetAnnot(page, i);
        if (annot == NULL) {
            continue;
        }
        bool isSearchAnnot = FPDFAnnot_GetSubtype(annot) == FPDF_ANNOT_HIGHLIGHT
                && !getAnnotWideString(annot, "MJSearch").empty();
        FPDFPage_CloseAnnot(annot);
        if (isSearchAnnot && FPDFPage_RemoveAnnot(page, i)) {
            removed++;
        }
    }

    return removed;
}

JNI_FUNC(jstring, PdfiumCore, nativeGetPageText)(JNI_ARGS, jlong pagePtr) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    FPDF_TEXTPAGE pageText = FPDFText_LoadPage(page);
    if (pageText == NULL) {
        return env->NewStringUTF("");
    }

    auto charCount = FPDFText_CountChars(pageText);
    if (charCount <= 0) {
        FPDFText_ClosePage(pageText);
        return env->NewStringUTF("");
    }
    jchar* str = (jchar*) malloc((charCount + 1) * sizeof(jchar));
    if (str == NULL) {
        FPDFText_ClosePage(pageText);
        return env->NewStringUTF("");
    }
    int length = FPDFText_GetText(pageText, 0, charCount, str);

    if (length > 0) {
        jstring result = env->NewString(str, length - 1);
        free(str);
        FPDFText_ClosePage(pageText);
        return result;
    }
    else {
        free(str);
        FPDFText_ClosePage(pageText);
        return env->NewStringUTF("");
    }
}

extern "C" FPDF_EXPORT size_t FPDF_CALLCONV
FPDFFont_GetFamilyName(FPDF_FONT font, char* buffer, size_t length);

JNI_FUNC(jobjectArray, PdfiumCore, nativeGetPageFonts)(JNI_ARGS, jlong pagePtr) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    jclass stringCls = env->FindClass("java/lang/String");
    if (page == NULL) {
        return env->NewObjectArray(0, stringCls, NULL);
    }

    std::set<std::string> entries;
    int objectCount = FPDFPage_CountObjects(page);
    for (int i = 0; i < objectCount; i++) {
        FPDF_PAGEOBJECT object = FPDFPage_GetObject(page, i);
        if (object == NULL || FPDFPageObj_GetType(object) != FPDF_PAGEOBJ_TEXT) {
            continue;
        }
        FPDF_FONT font = FPDFTextObj_GetFont(object);
        if (font == NULL) {
            continue;
        }
        size_t nameLength = FPDFFont_GetFamilyName(font, NULL, 0);
        if (nameLength == 0) {
            continue;
        }
        std::string name(nameLength, '\0');
        FPDFFont_GetFamilyName(font, &name[0], nameLength);
        while (!name.empty() && name[name.size() - 1] == '\0') {
            name.resize(name.size() - 1);
        }
        if (name.empty()) {
            continue;
        }
        int embedded = FPDFFont_GetIsEmbedded(font);
        entries.insert(name + "\t" + (embedded == 1 ? "1" : "0"));
    }

    jobjectArray result = env->NewObjectArray((jsize) entries.size(), stringCls, NULL);
    if (result == NULL) {
        return NULL;
    }
    jsize index = 0;
    for (std::set<std::string>::iterator it = entries.begin(); it != entries.end(); ++it) {
        jstring entry = env->NewStringUTF(it->c_str());
        env->SetObjectArrayElement(result, index++, entry);
        env->DeleteLocalRef(entry);
    }
    return result;
}

static jobjectArray textPageBounds(JNIEnv *env, jclass rectCls, FPDF_TEXTPAGE pageText, int start, int count) {
    int charStart = -1;
    for (int textIndex = start; textIndex < start + count && charStart < 0; ++textIndex) {
        charStart = FPDFText_GetCharIndexFromTextIndex(pageText, textIndex);
    }
    int charLast = -1;
    for (int textIndex = start + count - 1; textIndex >= start && charLast < 0; --textIndex) {
        charLast = FPDFText_GetCharIndexFromTextIndex(pageText, textIndex);
    }
    if (charStart < 0 || charLast < charStart) {
        return env->NewObjectArray(0, rectCls, 0);
    }

    int rectsCount = FPDFText_CountRects(pageText, charStart, charLast - charStart + 1);
    if (rectsCount < 0) {
        return env->NewObjectArray(0, rectCls, 0);
    }
    jmethodID constructorID = env->GetMethodID(rectCls, "<init>", "(IIII)V");
    jobjectArray array = env->NewObjectArray(rectsCount, rectCls, 0);
    if (array == NULL) {
        return NULL;
    }

    for (int i = 0; i < rectsCount; ++i) {
        double left = -1, top = -1, right = -1, bottom = -1;
        FPDFText_GetRect(pageText, i, &left, &top, &right, &bottom);
        jobject sizeObj = env->NewObject(
            rectCls, constructorID,
            (int) floor(left), (int) ceil(top), (int) floor(right), (int) ceil(bottom)
        );
        env->SetObjectArrayElement(array, i, sizeObj);
        env->DeleteLocalRef(sizeObj);
    }
    return array;
}

JNI_FUNC(jobjectArray, PdfiumCore, nativeGetPageTextBounds)(JNI_ARGS, jlong pagePtr, jint start, jint count) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    jclass rectCls = env->FindClass("android/graphics/Rect");
    FPDF_TEXTPAGE pageText = FPDFText_LoadPage(page);
    if (pageText == NULL) {
        return env->NewObjectArray(0, rectCls, 0);
    }
    jobjectArray array = textPageBounds(env, rectCls, pageText, start, count);
    FPDFText_ClosePage(pageText);
    return array;
}

JNI_FUNC(jobjectArray, PdfiumCore, nativeGetPageTextBoundsList)(JNI_ARGS, jlong pagePtr, jintArray starts, jintArray counts) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    jclass rectCls = env->FindClass("android/graphics/Rect");
    jclass rectArrayCls = env->FindClass("[Landroid/graphics/Rect;");
    jsize size = env->GetArrayLength(starts);
    if (env->GetArrayLength(counts) != size) {
        return NULL;
    }
    std::vector<jint> startValues(size);
    std::vector<jint> countValues(size);
    if (size > 0) {
        env->GetIntArrayRegion(starts, 0, size, startValues.data());
        env->GetIntArrayRegion(counts, 0, size, countValues.data());
    }
    jobjectArray result = env->NewObjectArray(size, rectArrayCls, NULL);
    if (result == NULL) {
        return NULL;
    }

    FPDF_TEXTPAGE pageText = FPDFText_LoadPage(page);
    for (jsize i = 0; i < size; ++i) {
        jobjectArray bounds = pageText == NULL
            ? env->NewObjectArray(0, rectCls, 0)
            : textPageBounds(env, rectCls, pageText, startValues[i], countValues[i]);
        if (bounds == NULL) {
            result = NULL;
            break;
        }
        env->SetObjectArrayElement(result, i, bounds);
        env->DeleteLocalRef(bounds);
    }
    if (pageText != NULL) {
        FPDFText_ClosePage(pageText);
    }
    return result;
}

JNI_FUNC(jlong, PdfiumCore, nativeLoadTextPage)(JNI_ARGS, jlong pagePtr) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    if (page == NULL) {
        return 0;
    }

    FPDF_TEXTPAGE textPage = FPDFText_LoadPage(page);
    return reinterpret_cast<jlong>(textPage);
}

JNI_FUNC(void, PdfiumCore, nativeCloseTextPage)(JNI_ARGS, jlong textPagePtr) {
    FPDF_TEXTPAGE textPage = reinterpret_cast<FPDF_TEXTPAGE>(textPagePtr);
    if (textPage != NULL) {
        FPDFText_ClosePage(textPage);
    }
}

JNI_FUNC(jint, PdfiumCore, nativeTextCountChars)(JNI_ARGS, jlong textPagePtr) {
    FPDF_TEXTPAGE textPage = reinterpret_cast<FPDF_TEXTPAGE>(textPagePtr);
    if (textPage == NULL) {
        return -1;
    }
    return FPDFText_CountChars(textPage);
}

JNI_FUNC(jint, PdfiumCore, nativeCharIndexAtPos)(JNI_ARGS, jlong textPagePtr,
    jdouble x,
    jdouble y,
    jdouble xTolerance,
    jdouble yTolerance
) {
    FPDF_TEXTPAGE textPage = reinterpret_cast<FPDF_TEXTPAGE>(textPagePtr);
    if (textPage == NULL) {
        return -1;
    }
    return FPDFText_GetCharIndexAtPos(textPage, x, y, xTolerance, yTolerance);
}

JNI_FUNC(jboolean, PdfiumCore, nativeLooseCharBox)(JNI_ARGS, jlong textPagePtr,
    jint index,
    jfloatArray out4
) {
    FPDF_TEXTPAGE textPage = reinterpret_cast<FPDF_TEXTPAGE>(textPagePtr);
    if (textPage == NULL || out4 == NULL || env->GetArrayLength(out4) < 4) {
        return false;
    }

    FS_RECTF rect;
    if (!FPDFText_GetLooseCharBox(textPage, index, &rect)) {
        return false;
    }

    jfloat values[4] = {
        static_cast<jfloat>(rect.left),
        static_cast<jfloat>(rect.bottom),
        static_cast<jfloat>(rect.right),
        static_cast<jfloat>(rect.top)
    };
    env->SetFloatArrayRegion(out4, 0, 4, values);
    return true;
}

JNI_FUNC(jboolean, PdfiumCore, nativeTightCharBox)(JNI_ARGS, jlong textPagePtr,
    jint index,
    jfloatArray out4
) {
    FPDF_TEXTPAGE textPage = reinterpret_cast<FPDF_TEXTPAGE>(textPagePtr);
    if (textPage == NULL || out4 == NULL || env->GetArrayLength(out4) < 4) {
        return false;
    }

    double left = 0, right = 0, bottom = 0, top = 0;
    if (!FPDFText_GetCharBox(textPage, index, &left, &right, &bottom, &top)) {
        return false;
    }

    jfloat values[4] = {
        static_cast<jfloat>(left),
        static_cast<jfloat>(bottom),
        static_cast<jfloat>(right),
        static_cast<jfloat>(top)
    };
    env->SetFloatArrayRegion(out4, 0, 4, values);
    return true;
}

JNI_FUNC(jfloatArray, PdfiumCore, nativeTextGetRects)(JNI_ARGS, jlong textPagePtr,
    jint start,
    jint count
) {
    FPDF_TEXTPAGE textPage = reinterpret_cast<FPDF_TEXTPAGE>(textPagePtr);
    if (textPage == NULL || count <= 0) {
        return env->NewFloatArray(0);
    }

    int rectCount = FPDFText_CountRects(textPage, start, count);
    if (rectCount <= 0) {
        return env->NewFloatArray(0);
    }

    std::vector<jfloat> values;
    values.reserve(rectCount * 4);
    for (int i = 0; i < rectCount; i++) {
        double left = 0, top = 0, right = 0, bottom = 0;
        if (!FPDFText_GetRect(textPage, i, &left, &top, &right, &bottom)) {
            continue;
        }
        values.push_back(static_cast<jfloat>(left));
        values.push_back(static_cast<jfloat>(bottom));
        values.push_back(static_cast<jfloat>(right));
        values.push_back(static_cast<jfloat>(top));
    }

    jfloatArray result = env->NewFloatArray(values.size());
    if (result != NULL && !values.empty()) {
        env->SetFloatArrayRegion(result, 0, values.size(), values.data());
    }
    return result;
}

JNI_FUNC(jdoubleArray, PdfiumCore, nativeTextCharMetrics)(JNI_ARGS, jlong textPagePtr,
    jint start,
    jint count
) {
    FPDF_TEXTPAGE textPage = reinterpret_cast<FPDF_TEXTPAGE>(textPagePtr);
    if (textPage == NULL || count <= 0) {
        return env->NewDoubleArray(0);
    }

    int charCount = FPDFText_CountChars(textPage);
    if (charCount <= 0) {
        return env->NewDoubleArray(0);
    }
    if (start < 0) {
        start = 0;
    }
    if (start >= charCount) {
        return env->NewDoubleArray(0);
    }

    int available = charCount - start;
    int safeCount = count < available ? count : available;
    if (safeCount <= 0) {
        return env->NewDoubleArray(0);
    }

    std::vector<jdouble> values;
    values.reserve(static_cast<size_t>(safeCount) * 9);
    for (int k = 0; k < safeCount; k++) {
        int i = start + k;
        double left = 0, bottom = 0, right = 0, top = 0;
        FS_RECTF looseRect;
        if (FPDFText_GetLooseCharBox(textPage, i, &looseRect)) {
            left = looseRect.left;
            bottom = looseRect.bottom;
            right = looseRect.right;
            top = looseRect.top;
        } else if (!FPDFText_GetCharBox(textPage, i, &left, &right, &bottom, &top)) {
            left = bottom = right = top = 0;
        }
        int fontFlags = -1;
        char fontName[128];
        if (FPDFText_GetFontInfo(textPage, i, fontName, sizeof(fontName), &fontFlags) == 0) {
            fontFlags = -1;
        }
        values.push_back(left);
        values.push_back(bottom);
        values.push_back(right);
        values.push_back(top);
        values.push_back(FPDFText_GetFontSize(textPage, i));
        values.push_back(static_cast<jdouble>(FPDFText_GetFontWeight(textPage, i)));
        values.push_back(static_cast<jdouble>(FPDFText_GetUnicode(textPage, i)));
        values.push_back(static_cast<jdouble>(FPDFText_GetCharAngle(textPage, i)));
        values.push_back(static_cast<jdouble>(fontFlags));
    }

    jdoubleArray result = env->NewDoubleArray(values.size());
    if (result != NULL && !values.empty()) {
        env->SetDoubleArrayRegion(result, 0, values.size(), values.data());
    }
    return result;
}

JNI_FUNC(jint, PdfiumCore, nativeCharUnicode)(JNI_ARGS, jlong textPagePtr, jint index) {
    FPDF_TEXTPAGE textPage = reinterpret_cast<FPDF_TEXTPAGE>(textPagePtr);
    if (textPage == NULL) {
        return 0;
    }
    return static_cast<jint>(FPDFText_GetUnicode(textPage, index));
}

JNI_FUNC(jstring, PdfiumCore, nativeTextRange)(JNI_ARGS, jlong textPagePtr,
    jint start,
    jint count
) {
    FPDF_TEXTPAGE textPage = reinterpret_cast<FPDF_TEXTPAGE>(textPagePtr);
    if (textPage == NULL || count <= 0) {
        return env->NewStringUTF("");
    }

    int charCount = FPDFText_CountChars(textPage);
    if (charCount <= 0) {
        return env->NewStringUTF("");
    }
    if (start < 0) {
        start = 0;
    }
    if (start >= charCount) {
        return env->NewStringUTF("");
    }

    int available = charCount - start;
    int safeCount = count < available ? count : available;
    if (safeCount <= 0) {
        return env->NewStringUTF("");
    }

    jchar *str = (jchar *) malloc((safeCount + 1) * sizeof(jchar));
    if (str == NULL) {
        return env->NewStringUTF("");
    }

    int len = FPDFText_GetText(textPage, start, safeCount, str);
    if (len <= 0) {
        free(str);
        return env->NewStringUTF("");
    }

    jstring result = env->NewString(str, len - 1);
    free(str);
    return result;
}

JNI_FUNC(jstring, PdfiumCore, nativeGetDocumentMetaText)(JNI_ARGS, jlong docPtr, jstring tag) {
    const char *ctag = env->GetStringUTFChars(tag, NULL);
    if (ctag == NULL) {
        return env->NewStringUTF("");
    }
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);

    size_t bufferLen = FPDF_GetMetaText(doc->pdfDocument, ctag, NULL, 0);
    if (bufferLen <= 2) {
        env->ReleaseStringUTFChars(tag, ctag);
        return env->NewStringUTF("");
    }
    std::wstring text;
    FPDF_GetMetaText(doc->pdfDocument, ctag, WriteInto(&text, bufferLen + 1), bufferLen);
    env->ReleaseStringUTFChars(tag, ctag);
    return env->NewString((jchar*) text.c_str(), bufferLen / 2 - 1);
}

JNI_FUNC(jobject, PdfiumCore, nativeGetFirstChildBookmark)(JNI_ARGS, jlong docPtr, jobject bookmarkPtr) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_BOOKMARK parent;
    if(bookmarkPtr == NULL) {
        parent = NULL;
    } else {
        jclass longClass = env->GetObjectClass(bookmarkPtr);
        jmethodID longValueMethod = env->GetMethodID(longClass, "longValue", "()J");

        jlong ptr = env->CallLongMethod(bookmarkPtr, longValueMethod);
        parent = reinterpret_cast<FPDF_BOOKMARK>(ptr);
    }
    FPDF_BOOKMARK bookmark = FPDFBookmark_GetFirstChild(doc->pdfDocument, parent);
    if (bookmark == NULL) {
        return NULL;
    }
    return NewLong(env, reinterpret_cast<jlong>(bookmark));
}

JNI_FUNC(jobject, PdfiumCore, nativeGetSiblingBookmark)(JNI_ARGS, jlong docPtr, jlong bookmarkPtr) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_BOOKMARK parent = reinterpret_cast<FPDF_BOOKMARK>(bookmarkPtr);
    FPDF_BOOKMARK bookmark = FPDFBookmark_GetNextSibling(doc->pdfDocument, parent);
    if (bookmark == NULL) {
        return NULL;
    }
    return NewLong(env, reinterpret_cast<jlong>(bookmark));
}

JNI_FUNC(jstring, PdfiumCore, nativeGetBookmarkTitle)(JNI_ARGS, jlong bookmarkPtr) {
    FPDF_BOOKMARK bookmark = reinterpret_cast<FPDF_BOOKMARK>(bookmarkPtr);
    size_t bufferLen = FPDFBookmark_GetTitle(bookmark, NULL, 0);
    if (bufferLen <= 2) {
        return env->NewStringUTF("");
    }
    std::wstring title;
    FPDFBookmark_GetTitle(bookmark, WriteInto(&title, bufferLen + 1), bufferLen);
    return env->NewString((jchar*) title.c_str(), bufferLen / 2 - 1);
}

JNI_FUNC(jlong, PdfiumCore, nativeGetBookmarkDestIndex)(JNI_ARGS, jlong docPtr, jlong bookmarkPtr) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_BOOKMARK bookmark = reinterpret_cast<FPDF_BOOKMARK>(bookmarkPtr);

    FPDF_DEST dest = FPDFBookmark_GetDest(doc->pdfDocument, bookmark);
    if (dest == NULL) {
        FPDF_ACTION action = FPDFBookmark_GetAction(bookmark);
        if (action != NULL && FPDFAction_GetType(action) == PDFACTION_GOTO) {
            dest = FPDFAction_GetDest(doc->pdfDocument, action);
        }
    }
    if (dest == NULL) {
        return -1;
    }
    return (jlong) FPDFDest_GetDestPageIndex(doc->pdfDocument, dest);
}

JNI_FUNC(jlongArray, PdfiumCore, nativeGetPageLinks)(JNI_ARGS, jlong pagePtr) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    std::vector<jlong> links;
    if (page != NULL) {
        int pos = 0;
        FPDF_LINK link;
        while (FPDFLink_Enumerate(page, &pos, &link)) {
            links.push_back(reinterpret_cast<jlong>(link));
        }
    }

    jlongArray result = env->NewLongArray(links.size());
    if (result == NULL) {
        return NULL;
    }
    if (!links.empty()) {
        env->SetLongArrayRegion(result, 0, links.size(), links.data());
    }
    return result;
}

JNI_FUNC(jobject, PdfiumCore, nativeGetDestPageIndex)(JNI_ARGS, jlong docPtr, jlong linkPtr) {
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_LINK link = reinterpret_cast<FPDF_LINK>(linkPtr);
    FPDF_DEST dest = FPDFLink_GetDest(doc->pdfDocument, link);
    if (dest == NULL) {
        return NULL;
    }
    unsigned long index = FPDFDest_GetDestPageIndex(doc->pdfDocument, dest);
    return NewInteger(env, (jint) index);
}

//JNI_FUNC(jstring, PdfiumCore, nativeGetLinkText)(JNI_ARGS, jlong docPtr, jlong linkPtr){
//    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
//    FPDF_LINK link = reinterpret_cast<FPDF_LINK>(linkPtr);
//
//
//
//    size_t bufferLen = FPDFAction_GetURIPath(doc->pdfDocument, action, NULL, 0);
//    if (bufferLen <= 0) {
//        return env->NewStringUTF("");
//    }
//    std::string uri;
//    FPDFAction_GetURIPath(doc->pdfDocument, action, WriteInto(&uri, bufferLen), bufferLen);
//    return env->NewStringUTF(uri.c_str());
//}

JNI_FUNC(jstring, PdfiumCore, nativeGetLinkURI)(JNI_ARGS, jlong docPtr, jlong linkPtr){
    DocumentFile *doc = reinterpret_cast<DocumentFile*>(docPtr);
    FPDF_LINK link = reinterpret_cast<FPDF_LINK>(linkPtr);
    FPDF_ACTION action = FPDFLink_GetAction(link);
    if (action == NULL) {
        return NULL;
    }
    size_t bufferLen = FPDFAction_GetURIPath(doc->pdfDocument, action, NULL, 0);
    if (bufferLen <= 0) {
        return env->NewStringUTF("");
    }
    std::string uri;
    FPDFAction_GetURIPath(doc->pdfDocument, action, WriteInto(&uri, bufferLen), bufferLen);
    return env->NewStringUTF(uri.c_str());
}

JNI_FUNC(jobject, PdfiumCore, nativeGetLinkRect)(JNI_ARGS, jlong linkPtr) {
    FPDF_LINK link = reinterpret_cast<FPDF_LINK>(linkPtr);
    FS_RECTF fsRectF;
    FPDF_BOOL result = FPDFLink_GetAnnotRect(link, &fsRectF);

    if (!result) {
        return NULL;
    }

    jclass clazz = env->FindClass("android/graphics/RectF");
    jmethodID constructorID = env->GetMethodID(clazz, "<init>", "(FFFF)V");
    return env->NewObject(clazz, constructorID, fsRectF.left, fsRectF.top, fsRectF.right, fsRectF.bottom);
}

JNI_FUNC(jobject, PdfiumCore, nativePageCoordsToDevice)(JNI_ARGS, jlong pagePtr, jint startX, jint startY, jint sizeX,
                                            jint sizeY, jint rotate, jdouble pageX, jdouble pageY) {
    FPDF_PAGE page = reinterpret_cast<FPDF_PAGE>(pagePtr);
    int deviceX, deviceY;

    FPDF_PageToDevice(page, startX, startY, sizeX, sizeY, rotate, pageX, pageY, &deviceX, &deviceY);

    jclass clazz = env->FindClass("android/graphics/Point");
    jmethodID constructorID = env->GetMethodID(clazz, "<init>", "(II)V");
    return env->NewObject(clazz, constructorID, deviceX, deviceY);
}

}//extern C
