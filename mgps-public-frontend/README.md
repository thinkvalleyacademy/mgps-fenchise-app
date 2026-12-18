# Mother's Goose public website

The public site at https://mothersgoose.in (Create React App).

| Path | What |
|---|---|
| `src/website/` | Home page, header, footer, shared styles (`site.css`) |
| `src/components/Gallery/` | `/gallery` page; photos listed in `src/data/galleryImages.js`, files in `public/GalleryImages/` |
| `src/components/public_page/quick-register-popup/` | Enquiry popup (posts to `/api/enquiries`) |
| `src/constants/` | Contact details and admission session |

Routes: `/`, `/gallery`. The old `/registrationQuery` link redirects to `/#enquire`,
which opens the enquiry popup. Bootstrap 5 is loaded from a CDN in `public/index.html`.

```bash
npm install && npm start     # http://localhost:3000
```

Deploy on the server: `docker-files/mgps-public/deploy.sh` (see `docs/deployment.md`).
