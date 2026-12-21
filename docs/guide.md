# Ask SeatRush

Use **Ask AI** beside the search box, or type a request in the search box and press Enter. Ordinary typing still filters the current list. The assistant starts a separate search across the published 30-day programme in the selected city. The city can be changed in a question.

[Desktop preview](assistant.jpg) · [Mobile preview](assistant-mobile.jpg)

## Try a conversation

1. Ask **Hindi movies for two under ₹600 total** in Pune.
2. Follow up with **After 6 pm**. The assistant keeps the language, group and budget.
3. Choose **Review seats** to see the suggested pair on the seat map. Check the total and place the hold yourself.
4. Choose **New search** for a different plan. Try **I want to make something with my hands**, **IMAX shows in Mumbai**, **cricket for three under ₹1,000 each** or **How do refunds work?**.
5. Save Beyond Orbit in a signed-in account and return home. **Picked for you** should offer similar events that you have not saved or booked. Sign out to see a general mix.

Availability changes as other guests hold or buy tickets. The assistant never charges a customer, places a hold or cancels a booking. Existing checkout, refund and entry rules still apply.

## Local model

The Spring Boot process runs [quantized MiniLM through LangChain4j](https://central.sonatype.com/artifact/dev.langchain4j/langchain4j-embeddings-all-minilm-l6-v2-q). Maven installs the model and CPU runtime during the first build. The browser needs no model files. Inference uses no hosted API, account, paid quota or GPU. The first request can take longer while the model loads.

- MiniLM maps questions and event descriptions to vectors. SeatRush ranks by cosine similarity, title and keyword matches, category and the signed-in user's saved and paid event interests. A diversity pass reduces repetition for new visitors. Only public event embeddings are cached, with a 256-document limit. An edited description gets a fresh embedding.
- The assistant uses structured English filters for cities, titles, venues, categories, language, common formats, time windows, weekdays, relative dates, ISO dates, party size and price. Dates use India time. **Under** is exclusive, **up to** is inclusive. Prices are per ticket unless you specify a total. The displayed price covers the entire group before any coupon.
- Published shows, active claims, payments and inventory are read under one PostgreSQL snapshot. Ranking runs after the connection is released. Each result uses a single eligible performance. Reserved groups of up to six must fit side by side in one row. The selector prefers cheaper seats and then a block near the centre. General admission passes only the quantity.
- The booking screen rechecks suggested units against current inventory. The server independently verifies holds and totals. A suggestion URL conveys no authority or reservation.
- Answers about payments, QR codes and refunds use the app's rules. This is a focused event assistant. It does not generate unrestricted chat, infer every possible phrase or use external event data. When a hard condition has no result, change the filters. If the local model cannot load, catalogue filtering remains available.

## API and privacy

Send `POST /api/guide` with the session CSRF token. Guests can search without signing in. A request contains a city and up to eight messages of at most 240 characters each. An empty list requests recommendations.

```json
{"city":"Pune","turns":["Hindi movies for two under ₹600 total","After 6 pm"]}
```

The response includes the recognized filters, matching showtimes, total prices, available counts, proposed units, labels and handoff details. The authenticated principal determines whose interests may be read. The model processes catalogue text and the search query locally. It does not receive account credentials, payment data or QR codes. The assistant does not persist conversation history. Main search text can appear in the ordinary search URL. Avoid entering personal information.

The portfolio version reads current inventory and ranks the small local catalogue in memory. Before scaling, add rate limits, narrow inventory reads to candidate performances and benchmark latency and memory on the deployment target. No new hosting service was provisioned.
