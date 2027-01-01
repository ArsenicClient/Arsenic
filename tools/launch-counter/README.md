# Launch counter

A Cloudflare Worker that counts how often Arsenic is launched each day. It keeps one number per day, version, edition
(main, legit, visual, qol, dev) and game (Lunar, Forge, vanilla). It never reads or stores IP addresses, names, UUIDs, hardware
or anything else about a person, and its request logs are switched off.

The client's side is `src/main/java/arsenic/utils/java/LaunchCounter.java`.

```sh
npx wrangler login
npx wrangler deploy                                      # creates the database the first time
npx wrangler d1 migrations apply launch-counter --remote
npx wrangler secret put STATS_PASSWORD                   # for the page with the totals
```

Open the Worker's address in a browser to see the totals (any user name, and that password).
