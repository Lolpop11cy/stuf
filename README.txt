ZARanks plugin (Paper 1.21.x, Java 21)

BUILD (needs Java 21 + Maven):  mvn package   ->  target/ZARanks.jar
Put ZARanks.jar in the server plugins folder and start the server once.

SETUP
1. Needs LuckPerms. Make the groups once:  /lp creategroup plus   and   /lp creategroup vip
2. Edit plugins/ZARanks/config.yml: set api-url (your store address) and plugin-key
   (the PLUGIN_KEY from your Vercel settings). Then run /zaranks reload.
3. Done. Every 30 seconds it checks the store and gives or removes ranks.
   If the buyer has never joined the server, it waits and gives the rank when they join.

COMMANDS: /zaranks poll (check now)   /zaranks reload (reload config)
