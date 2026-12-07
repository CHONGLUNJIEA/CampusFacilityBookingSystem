package api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import exception.LowCreditScoreException;
import exception.SlotConflictException;
import model.Booking;
import model.Facility;
import service.BookingManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;

public class BookingHttpServer {
    private static final int DEFAULT_PORT = 8080;
    private static final int MAX_JSON_BODY_BYTES = 64 * 1024;

    private final BookingManager bookingManager;
    private final HttpServer server;

    public BookingHttpServer(int port, BookingManager bookingManager) throws IOException {
        this.bookingManager = bookingManager;
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        this.server.createContext("/", this::handleRequest);
    }

    public void start() {
        server.start();
        System.out.println("Booking HTTP server listening on port "
                + server.getAddress().getPort());
    }

    public void stop() {
        server.stop(0);
    }

    private void handleRequest(HttpExchange exchange) throws IOException {
        addCorsHeaders(exchange);
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }

        try {
            dispatch(exchange);
        } catch (RequestBodyTooLargeException e) {
            sendJson(exchange, 413, errorJson(e.getMessage()));
        } catch (SlotConflictException e) {
            sendJson(exchange, 409, conflictErrorJson(
                    e.getMessage(), e.getAlternativeSuggestion()));
        } catch (LowCreditScoreException e) {
            sendJson(exchange, 403, errorJson(e.getMessage()));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, errorJson(e.getMessage()));
        } catch (IllegalStateException e) {
            sendJson(exchange, 409, errorJson(e.getMessage()));
        } catch (IOException e) {
            sendJson(exchange, 500, errorJson("Storage or server I/O error."));
        }
    }

    private void dispatch(HttpExchange exchange) throws IOException,
            SlotConflictException, LowCreditScoreException, RequestBodyTooLargeException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        Parameters parameters = parseQuery(exchange.getRequestURI().getRawQuery());

        if ("POST".equalsIgnoreCase(method)
                && ("/api/bookings".equals(path)
                || "/api/checkin".equals(path)
                || "/api/attendance".equals(path)
                || "/api/admin/credit".equals(path)
                || "/api/admin/delete-booking".equals(path)
                || "/api/student/history/delete".equals(path)
                || "/api/ai-chat".equals(path))) {
            Parameters bodyParameters = parseJsonRequestBody(exchange);
            for (int i = 0; i < bodyParameters.paramCount; i++) {
                parameters.putParam(bodyParameters.keys[i], bodyParameters.values[i]);
            }
        }

        if ("/api/facilities".equals(path) && "GET".equalsIgnoreCase(method)) {
            sendJson(exchange, 200, facilitiesJson(bookingManager.getFacilities()));
        } else if ("/api/bookings".equals(path) && "GET".equalsIgnoreCase(method)) {
            sendJson(exchange, 200, bookingsJson(bookingManager.getBookings()));
        } else if ("/api/bookings".equals(path) && "POST".equalsIgnoreCase(method)) {
            Booking booking = bookingManager.createBooking(
                    required(parameters, "studentId"),
                    required(parameters, "facilityId"),
                    required(parameters, "date"),
                    integerParameter(parameters, "startHour"),
                    integerParameter(parameters, "endHour"),
                    integerParameter(parameters, "groupSize"));
            sendJson(exchange, 201, bookingJson(booking));
        } else if ("/api/checkin".equals(path) && "POST".equalsIgnoreCase(method)) {
            Booking booking = bookingManager.checkInBooking(
                    required(parameters, "bookingId"),
                    required(parameters, "studentId"));
            sendJson(exchange, 200, bookingJson(booking));
        } else if ("/api/attendance".equals(path) && "POST".equalsIgnoreCase(method)) {
            Booking booking = bookingManager.markAttendance(
                    required(parameters, "bookingId"),
                    required(parameters, "attendance").toUpperCase(),
                    parameters.getParam("leaveTime"));
            sendJson(exchange, 200, bookingJson(booking));
        } else if ("/api/admin/delete-booking".equals(path)
                && "POST".equalsIgnoreCase(method)) {
            Booking removed = bookingManager.deleteBooking(
                    required(parameters, "bookingId"));
            sendJson(exchange, 200, bookingJson(removed));
        } else if ("/api/student/history/delete".equals(path)
                && "POST".equalsIgnoreCase(method)) {
            String studentId = required(parameters, "studentId");
            String response;
            if (parameters.getParam("index") != null) {
                response = bookingManager.deleteCreditHistoryEntry(
                        studentId, integerParameter(parameters, "index"));
            } else {
                response = bookingManager.deleteCreditHistory(studentId);
            }
            sendJson(exchange, 200, response);
        } else if ("/api/simulate-timeout".equals(path)
                && "POST".equalsIgnoreCase(method)) {
            int releasedCount = bookingManager.releaseOverdueBookings();
            sendJson(exchange, 200, "{\"releasedCount\":" + releasedCount + "}");
        } else if ("/api/stats".equals(path) && "GET".equalsIgnoreCase(method)) {
            sendJson(exchange, 200, bookingManager.getSystemStatsJson());
        } else if ("/api/ai-insights".equals(path) && "GET".equalsIgnoreCase(method)) {
            sendJson(exchange, 200,
                    "{\"insights\":" + jsonString(bookingManager.getAiInsights()) + "}");
        } else if ("/api/student".equals(path) && "GET".equalsIgnoreCase(method)) {
            sendJson(exchange, 200, bookingManager.getStudentDetailsJson(
                    required(parameters, "studentId")));
        } else if ("/api/admin/credit".equals(path)
                && "POST".equalsIgnoreCase(method)) {
            String reason = parameters.getParam("reason");
            if (reason == null) {
                reason = "Manual adjustment by Admin";
            }
            sendJson(exchange, 200, bookingManager.updateStudentCreditScore(
                    required(parameters, "studentId"),
                    integerParameter(parameters, "newScore"),
                    reason));
        } else if ("/api/ai-chat".equals(path) && "POST".equalsIgnoreCase(method)) {
            String reply = bookingManager.getBookingAssistantReply(
                    required(parameters, "question"));
            sendJson(exchange, 200, "{\"reply\":" + jsonString(reply) + "}");
        } else if (isKnownPath(path)) {
            exchange.getResponseHeaders().set("Allow", allowedMethods(path));
            sendJson(exchange, 405, errorJson("Method not allowed."));
        } else {
            sendJson(exchange, 404, errorJson("Endpoint not found."));
        }
    }

    private static void addCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Headers", "Content-Type, Authorization");
    }

    private static Parameters parseQuery(String rawQuery) throws IOException {
        Parameters parameters = new Parameters();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return parameters;
        }

        int pairStart = 0;
        while (pairStart <= rawQuery.length()) {
            int pairEnd = rawQuery.indexOf('&', pairStart);
            if (pairEnd < 0) {
                pairEnd = rawQuery.length();
            }
            String pair = rawQuery.substring(pairStart, pairEnd);
            if (!pair.isEmpty()) {
                int separator = pair.indexOf('=');
                String rawKey = separator < 0 ? pair : pair.substring(0, separator);
                String rawValue = separator < 0 ? "" : pair.substring(separator + 1);
                parameters.putParam(
                        URLDecoder.decode(rawKey, "UTF-8"),
                        URLDecoder.decode(rawValue, "UTF-8"));
            }
            if (pairEnd == rawQuery.length()) {
                break;
            }
            pairStart = pairEnd + 1;
        }
        return parameters;
    }

    private static Parameters parseJsonRequestBody(HttpExchange exchange)
            throws IOException, RequestBodyTooLargeException {
        Parameters values = new Parameters();
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null) {
            return values;
        }
        int parameterSeparator = contentType.indexOf(';');
        String mediaType = parameterSeparator < 0
                ? contentType.trim()
                : contentType.substring(0, parameterSeparator).trim();
        if (!"application/json".equalsIgnoreCase(mediaType)) {
            return values;
        }

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int totalBytes = 0;
        try (InputStream input = exchange.getRequestBody()) {
            int bytesRead;
            while ((bytesRead = input.read(buffer)) != -1) {
                totalBytes += bytesRead;
                if (totalBytes > MAX_JSON_BODY_BYTES) {
                    throw new RequestBodyTooLargeException(
                            "JSON request body exceeds 65536 bytes.");
                }
                body.write(buffer, 0, bytesRead);
            }
        }
        return new JsonObjectParser(new String(body.toByteArray(), "UTF-8")).parse();
    }

    private static String required(Parameters parameters, String name) {
        String value = parameters.getParam(name);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Missing required parameter: " + name);
        }
        return value;
    }

    private static int integerParameter(Parameters parameters, String name) {
        String value = required(parameters, name);
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "Parameter " + name + " must be an integer.");
        }
    }

    private static boolean isKnownPath(String path) {
        return "/api/facilities".equals(path)
                || "/api/bookings".equals(path)
                || "/api/checkin".equals(path)
                || "/api/attendance".equals(path)
                || "/api/admin/delete-booking".equals(path)
                || "/api/student/history/delete".equals(path)
                || "/api/simulate-timeout".equals(path)
                || "/api/stats".equals(path)
                || "/api/ai-insights".equals(path)
                || "/api/student".equals(path)
                || "/api/admin/credit".equals(path)
                || "/api/ai-chat".equals(path);
    }

    private static String allowedMethods(String path) {
        if ("/api/bookings".equals(path)) {
            return "GET, POST, OPTIONS";
        }
        if ("/api/facilities".equals(path)
                || "/api/stats".equals(path)
                || "/api/ai-insights".equals(path)
                || "/api/student".equals(path)) {
            return "GET, OPTIONS";
        }
        if ("/api/admin/credit".equals(path)) {
            return "POST, OPTIONS";
        }
        if ("/api/attendance".equals(path)
                || "/api/admin/delete-booking".equals(path)
                || "/api/student/history/delete".equals(path)
                || "/api/simulate-timeout".equals(path)
                || "/api/ai-chat".equals(path)) {
            return "POST, OPTIONS";
        }
        return "POST, OPTIONS";
    }

    private static String facilitiesJson(Facility[] facilities) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < facilities.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            Facility facility = facilities[i];
            json.append("{\"id\":").append(jsonString(facility.getFacilityId()))
                    .append(",\"name\":").append(jsonString(facility.getName()))
                    .append(",\"type\":").append(jsonString(facility.getFacilityType()))
                    .append(",\"capacity\":").append(facility.getCapacity())
                    .append('}');
        }
        return json.append(']').toString();
    }

    private static String bookingsJson(Booking[] bookings) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < bookings.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append(bookingJson(bookings[i]));
        }
        return json.append(']').toString();
    }

    private static String bookingJson(Booking booking) {
        return new StringBuilder("{")
                .append("\"bookingId\":").append(jsonString(booking.getBookingId()))
                .append(",\"studentId\":").append(jsonString(booking.getStudentId()))
                .append(",\"facilityId\":").append(jsonString(booking.getFacilityId()))
                .append(",\"date\":").append(jsonString(booking.getDate()))
                .append(",\"startHour\":").append(booking.getStartHour())
                .append(",\"endHour\":").append(booking.getEndHour())
                .append(",\"groupSize\":").append(booking.getGroupSize())
                .append(",\"status\":").append(jsonString(booking.getStatus()))
                .append(",\"leaveTime\":").append(jsonString(booking.getLeaveTime()))
                .append('}')
                .toString();
    }

    private static String errorJson(String message) {
        return "{\"error\":" + jsonString(
                message == null ? "Request failed." : message) + "}";
    }

    private static String conflictErrorJson(String message, String suggestion) {
        return "{\"error\":" + jsonString(
                message == null ? "Booking time conflict." : message)
                + ",\"alternativeSuggestion\":" + jsonString(suggestion) + "}";
    }

    private static String jsonString(String value) {
        if (value == null) {
            return "null";
        }

        StringBuilder escaped = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            switch (character) {
                case '"':
                    escaped.append("\\\"");
                    break;
                case '\\':
                    escaped.append("\\\\");
                    break;
                case '\b':
                    escaped.append("\\b");
                    break;
                case '\f':
                    escaped.append("\\f");
                    break;
                case '\n':
                    escaped.append("\\n");
                    break;
                case '\r':
                    escaped.append("\\r");
                    break;
                case '\t':
                    escaped.append("\\t");
                    break;
                default:
                    if (character < 0x20) {
                        escaped.append("\\u");
                        String hex = Integer.toHexString(character);
                        for (int padding = hex.length(); padding < 4; padding++) {
                            escaped.append('0');
                        }
                        escaped.append(hex);
                    } else {
                        escaped.append(character);
                    }
            }
        }
        return escaped.append('"').toString();
    }

    private static boolean isValidJsonNumber(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }

        int position = 0;
        if (value.charAt(position) == '-') {
            position++;
            if (position == value.length()) {
                return false;
            }
        }

        if (value.charAt(position) == '0') {
            position++;
            if (position < value.length() && isAsciiDigit(value.charAt(position))) {
                return false;
            }
        } else {
            if (value.charAt(position) < '1' || value.charAt(position) > '9') {
                return false;
            }
            while (position < value.length() && isAsciiDigit(value.charAt(position))) {
                position++;
            }
        }

        if (position < value.length() && value.charAt(position) == '.') {
            position++;
            int fractionStart = position;
            while (position < value.length() && isAsciiDigit(value.charAt(position))) {
                position++;
            }
            if (fractionStart == position) {
                return false;
            }
        }

        if (position < value.length()
                && (value.charAt(position) == 'e' || value.charAt(position) == 'E')) {
            position++;
            if (position < value.length()
                    && (value.charAt(position) == '+' || value.charAt(position) == '-')) {
                position++;
            }
            int exponentStart = position;
            while (position < value.length() && isAsciiDigit(value.charAt(position))) {
                position++;
            }
            if (exponentStart == position) {
                return false;
            }
        }
        return position == value.length();
    }

    private static boolean isAsciiDigit(char character) {
        return Character.isDigit(character) && character >= '0' && character <= '9';
    }

    private static void sendJson(HttpExchange exchange, int statusCode, String json)
            throws IOException {
        byte[] response = json.getBytes("UTF-8");
        exchange.getResponseHeaders().set(
                "Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(statusCode, response.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(response);
        }
    }

    public static void main(String[] args) throws IOException {
        BookingManager bookingManager = new BookingManager();
        int port = DEFAULT_PORT;
        String portEnv = System.getenv("PORT");
        if (portEnv != null) {
            try {
                port = Integer.parseInt(portEnv.trim());
            } catch (NumberFormatException e) {
                port = DEFAULT_PORT;
            }
        }
        new BookingHttpServer(port, bookingManager).start();
    }

    private static final class Parameters {
        private final String[] keys = new String[32];
        private final String[] values = new String[32];
        private int paramCount = 0;

        private void putParam(String key, String value) {
            for (int i = 0; i < paramCount; i++) {
                if (keys[i].equals(key)) {
                    values[i] = value;
                    return;
                }
            }
            if (paramCount >= keys.length) {
                throw new IllegalArgumentException("Too many request parameters.");
            }
            keys[paramCount] = key;
            values[paramCount] = value;
            paramCount++;
        }

        private String getParam(String key) {
            for (int i = 0; i < paramCount; i++) {
                if (keys[i].equals(key)) {
                    return values[i];
                }
            }
            return null;
        }
    }

    private static final class JsonObjectParser {
        private final String json;
        private int position;

        private JsonObjectParser(String json) {
            this.json = json;
        }

        private Parameters parse() {
            Parameters parameters = new Parameters();
            skipWhitespace();
            expect('{');
            skipWhitespace();
            if (consume('}')) {
                ensureEnd();
                return parameters;
            }

            while (true) {
                skipWhitespace();
                String key = parseString();
                skipWhitespace();
                expect(':');
                skipWhitespace();
                parameters.putParam(key, parseScalarValue());
                skipWhitespace();
                if (consume('}')) {
                    ensureEnd();
                    return parameters;
                }
                expect(',');
            }
        }

        private String parseScalarValue() {
            if (position < json.length() && json.charAt(position) == '"') {
                return parseString();
            }

            int start = position;
            while (position < json.length()) {
                char character = json.charAt(position);
                if (character == ',' || character == '}' || isWhitespace(character)) {
                    break;
                }
                position++;
            }
            String value = json.substring(start, position);
            if (!"true".equals(value) && !"false".equals(value)
                    && !"null".equals(value) && !isValidJsonNumber(value)) {
                throw invalidJson("Expected a JSON string, number, boolean, or null value.");
            }
            return value;
        }

        private String parseString() {
            expect('"');
            StringBuilder value = new StringBuilder();
            while (position < json.length()) {
                char character = json.charAt(position++);
                if (character == '"') {
                    return value.toString();
                }
                if (character < 0x20) {
                    throw invalidJson("Unescaped control character in JSON string.");
                }
                if (character != '\\') {
                    value.append(character);
                    continue;
                }

                if (position >= json.length()) {
                    throw invalidJson("Incomplete escape sequence in JSON string.");
                }
                char escaped = json.charAt(position++);
                switch (escaped) {
                    case '"':
                    case '\\':
                    case '/':
                        value.append(escaped);
                        break;
                    case 'b':
                        value.append('\b');
                        break;
                    case 'f':
                        value.append('\f');
                        break;
                    case 'n':
                        value.append('\n');
                        break;
                    case 'r':
                        value.append('\r');
                        break;
                    case 't':
                        value.append('\t');
                        break;
                    case 'u':
                        value.append(parseUnicodeEscape());
                        break;
                    default:
                        throw invalidJson("Invalid escape sequence in JSON string.");
                }
            }
            throw invalidJson("Unterminated JSON string.");
        }

        private char parseUnicodeEscape() {
            if (position + 4 > json.length()) {
                throw invalidJson("Incomplete Unicode escape sequence.");
            }
            int codeUnit = 0;
            for (int i = 0; i < 4; i++) {
                int digit = Character.digit(json.charAt(position++), 16);
                if (digit < 0) {
                    throw invalidJson("Invalid Unicode escape sequence.");
                }
                codeUnit = (codeUnit << 4) | digit;
            }
            return (char) codeUnit;
        }

        private void ensureEnd() {
            skipWhitespace();
            if (position != json.length()) {
                throw invalidJson("Unexpected content after JSON object.");
            }
        }

        private void expect(char expected) {
            if (!consume(expected)) {
                throw invalidJson("Expected '" + expected + "'.");
            }
        }

        private boolean consume(char expected) {
            if (position < json.length() && json.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private void skipWhitespace() {
            while (position < json.length() && isWhitespace(json.charAt(position))) {
                position++;
            }
        }

        private boolean isWhitespace(char character) {
            return character == ' ' || character == '\t'
                    || character == '\n' || character == '\r';
        }

        private IllegalArgumentException invalidJson(String message) {
            return new IllegalArgumentException(
                    "Invalid JSON request body at character " + position + ": " + message);
        }
    }

    private static final class RequestBodyTooLargeException extends Exception {
        private RequestBodyTooLargeException(String message) {
            super(message);
        }
    }
}
