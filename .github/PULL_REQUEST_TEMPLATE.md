## Summary
Briefly describe the changes introduced by this pull request.

## Related Issue
Closes #(issue)

## Changes Made
- [ ] Core SDK (`:logrelay`)
- [ ] Unit Tests (`:logrelay:testDebugUnitTest`)
- [ ] Sample App (`:app`)
- [ ] Documentation / CI

## Verification Checklist
- [ ] `./gradlew :logrelay:testDebugUnitTest` passes
- [ ] `./gradlew :logrelay:assembleDebug :app:assembleDebug` passes
- [ ] `./gradlew :logrelay:lintDebug` passes with no new errors
- [ ] No restricted hardware IDs introduced (IMEI/MAC/Serial/`ANDROID_ID`)
- [ ] New public APIs include KDoc and PII scrubbing where applicable
