# ReliqueWhitelister

Discord-powered whitelist for Paper 1.21+ (Java 21).

## Build
`mvn package` -> `target/ReliqueWhitelister-1.0.0.jar`
(or push to GitHub: Actions builds the jar for you, download it from the run's Artifacts)

## Discord Developer Portal
1. Bot tab -> enable **MESSAGE CONTENT INTENT**
2. Bot tab -> turn **PUBLIC BOT off** (nobody else can invite it)
3. Invite with scopes `bot` + `applications.commands`, permissions: View Channels, Send Messages, Add Reactions, Use External Emojis
4. Copy the token + your server ID into `plugins/ReliqueWhitelister/config.yml`, then `/rwl reload`

## Discord commands
/whitelist add <player> | remove <player> | list
/whitelist success-emoji <emoji> | failure-emoji <emoji>   (Manage Server)
/whitelist role add <role> [limit] [admin] | remove <role> | list   (Manage Server)

## In-game (permission reliquewhitelister.admin)
/rwl add|remove|list|reload|successemoji|failureemoji|role

First start downloads JDA automatically, so the server needs internet once.
