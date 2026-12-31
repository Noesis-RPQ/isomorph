<p align="center">
  <img src="assets/hero.png" alt="Isomorph" width="100%"/>
</p>

Client-side CPU optimization companion for Minecraft. Built to run alongside Sodium, Lithium, ImmediatelyFast, ModernFix, and other performance mods without replacing them.

<p align="center">
  <img src="assets/showcase.png" alt="Isomorph Showcase" width="100%"/>
</p>

<p align="center">
  <img src="assets/benchmarks.png" alt="Isomorph Benchmarks" width="100%"/>
</p>

## Supported Versions

| Minecraft | Loaders | Java |
|---|---|---|
| `26.4.1` | Fabric, NeoForge | 25+ |
| `26.3` | Fabric, NeoForge | 25+ |
| `1.21.11` | Fabric, NeoForge | 21+ |
| `1.21.1` | Fabric, NeoForge | 21+ |

## Runtime Flags

```bash
-Disomorph.enabled=false
-Disomorph.module.<gui|entities|particles|light|bitstorage|text>=false
```

## Building

```bash
./gradlew build
```

## License

PolyForm Shield License 1.0.0 - see [LICENSE](LICENSE).
