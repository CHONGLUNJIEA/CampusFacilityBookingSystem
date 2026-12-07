# Smart Campus Facility Booking System

The Java application uses JDK APIs only and fixed arrays for runtime storage
and request parameters.

## Compile and run

From the `full backend` directory, compile with JDK 25:

```powershell
$sources = Get-ChildItem .\src\main\java -Recurse -Filter *.java |
    ForEach-Object { $_.FullName }
javac --release 25 -d out $sources
java -cp out api.BookingHttpServer
```

The API listens on port `8080`. Run the console demonstration in another
terminal with `java -cp out main.ConsoleDemoTest`.

The server creates `data/facilities.txt`, `data/students.txt`,
`data/bookings.txt`, and `data/credit_history.txt` for persistence. It seeds
students `S001` through `S999` when they are missing. AI recommendations are
optional; add `API_KEY`, `API_URL`, and `MODEL` entries to a local `config.txt`
to enable them. Without that file, the booking service uses its deterministic
recommendation fallback.

## API endpoints

- `GET /api/facilities`
- `GET /api/bookings`
- `POST /api/bookings`
- `POST /api/checkin`
- `POST /api/simulate-timeout`
- `GET /api/stats`
- `GET /api/ai-insights`
- `GET /api/student?studentId=S001`
- `POST /api/admin/credit` (`studentId`, `newScore`, optional `reason`)
- `POST /api/attendance` (`bookingId`, `attendance`, optional `leaveTime`)
- `POST /api/admin/delete-booking` (`bookingId`)
- `POST /api/student/history/delete` (`studentId`, optional `index`)
- `POST /api/ai-chat` (`question`) — AI booking assistant. All AI traffic goes
  through `service.AIHelper.ask`, which reads `API_KEY`/`API_URL`/`MODEL` from
  `config.txt` and appends every prompt/reply to `ai_log.txt`. If the key or
  connection is unavailable, `AIServiceException` is caught and a clear
  fallback reply is returned so the rest of the system keeps working.
