# Wallet service

Run from the project root with `./mvnw spring-boot:run`.

## Verify persistence across restarts

The app uses H2 file mode at `./data/wallet`, relative to the directory where you start it. Account balances survive restarts when you launch the app from the same directory.

1. Start the app. In a separate PowerShell window, create an account and deposit 500 paise.

   ```powershell
   $account = Invoke-RestMethod -Method Post -Uri http://localhost:8080/accounts
   $url = "http://localhost:8080/accounts/$($account.id)"
   Invoke-RestMethod -Method Post -Uri "$url/deposit" -ContentType application/json -Body '{"amount":500}'
   ```

2. Stop the app with Ctrl+C and rerun `./mvnw spring-boot:run` from the project root.
3. In the same PowerShell window you used to create the account, run `Invoke-RestMethod -Uri $url`. Confirm the account still shows a balance of 500 paise.
