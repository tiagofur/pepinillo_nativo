// Command orphan-photos finds profile photos whose account no longer exists
// (#618). It only lists them, unless it is told to delete an exact number.
package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"io"
	"os"
	"sort"
	"time"

	"github.com/google/uuid"

	"pepinillo/backend/internal/adapters/repositories/postgres"
	"pepinillo/backend/internal/adapters/storage/minio"
	"pepinillo/backend/internal/config"
)

type photoStore interface {
	ListProfileImages(ctx context.Context) ([]minio.ProfileImage, error)
	DeleteProfileImages(ctx context.Context, userID string) error
}

type accountStore interface {
	ExistingIDs(ctx context.Context, ids []string) (map[string]bool, error)
}

func main() {
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Minute)
	defer cancel()
	if err := start(ctx, os.Args[1:], os.Stdout); err != nil {
		if errors.Is(err, flag.ErrHelp) {
			return
		}
		fmt.Fprintln(os.Stderr, "Error:", err)
		os.Exit(1)
	}
}

func start(ctx context.Context, args []string, out io.Writer) error {
	flags := flag.NewFlagSet("orphan-photos", flag.ContinueOnError)
	deleteCount := flags.Int("delete", 0, "borra las fotos huérfanas, solo si son exactamente este número")
	if err := flags.Parse(args); err != nil {
		return err
	}
	if flags.NArg() > 0 || *deleteCount < 0 {
		return errors.New("argumentos no válidos; usa -h para ver la ayuda")
	}

	cfg, err := config.Load()
	if err != nil {
		return err
	}
	if cfg.MinIOEndpoint == "" || cfg.MinIOAccessKey == "" || cfg.MinIOSecretKey == "" {
		return errors.New("este servidor no tiene almacén de fotos configurado (MINIO_*); no hay nada que revisar")
	}
	photos, err := minio.OpenStorage(cfg.MinIOEndpoint, cfg.MinIOAccessKey, cfg.MinIOSecretKey, cfg.MinIOBucket, cfg.MinIOPublicBaseURL, cfg.MinIOUseSSL)
	if err != nil {
		return fmt.Errorf("almacén de fotos: %w", err)
	}
	db, err := postgres.NewDB(cfg.DatabaseURL)
	if err != nil {
		return fmt.Errorf("base de datos: %w", err)
	}
	return run(ctx, photos, postgres.NewUserRepository(db), *deleteCount, out)
}

type folder struct {
	userID string
	photos int
	bytes  int64
	newest time.Time
}

func run(ctx context.Context, photos photoStore, accounts accountStore, deleteCount int, out io.Writer) error {
	// Photos are listed before accounts are checked, so somebody who signs up
	// and uploads in between can never look like a deleted account.
	images, err := photos.ListProfileImages(ctx)
	if err != nil {
		return err
	}
	folders := map[string]*folder{}
	var ids []string
	unknown := 0
	for _, image := range images {
		// Accounts are canonical UUIDs. Anything else was not put there by the
		// upload code, so it is reported and never deleted.
		if id, err := uuid.Parse(image.UserID); err != nil || id.String() != image.UserID {
			unknown++
			continue
		}
		f := folders[image.UserID]
		if f == nil {
			f = &folder{userID: image.UserID}
			folders[image.UserID] = f
			ids = append(ids, image.UserID)
		}
		f.photos++
		f.bytes += image.Size
		if image.LastModified.After(f.newest) {
			f.newest = image.LastModified
		}
	}
	existing, err := accounts.ExistingIDs(ctx, ids)
	if err != nil {
		return err
	}

	var orphans []*folder
	kept, orphanPhotos := 0, 0
	var orphanBytes int64
	for _, f := range folders {
		if existing[f.userID] {
			kept += f.photos
			continue
		}
		orphans = append(orphans, f)
		orphanPhotos += f.photos
		orphanBytes += f.bytes
	}
	sort.Slice(orphans, func(i, j int) bool { return orphans[i].userID < orphans[j].userID })

	fmt.Fprintf(out, "Fotos de cuentas que existen (no se tocan): %d\n", kept)
	fmt.Fprintf(out, "Fotos huérfanas: %d, de %d cuentas eliminadas (%.1f MB)\n", orphanPhotos, len(orphans), float64(orphanBytes)/(1<<20))
	if unknown > 0 {
		fmt.Fprintf(out, "Archivos con un nombre inesperado (no se tocan): %d\n", unknown)
	}
	for _, f := range orphans {
		fmt.Fprintf(out, "  cuenta %s: %d foto(s), la última del %s\n", f.userID, f.photos, f.newest.UTC().Format("2006-01-02"))
	}
	if orphanPhotos == 0 {
		fmt.Fprintln(out, "No hay nada que borrar.")
		return nil
	}
	// The same picture appears when the tool reads the wrong database.
	if kept == 0 {
		fmt.Fprintln(out, "AVISO: ninguna foto pertenece a una cuenta existente. Comprueba que la base de datos es la correcta.")
	}
	if deleteCount == 0 {
		fmt.Fprintf(out, "No se ha borrado nada. Para borrarlas sin vuelta atrás, repite con: -delete %d\n", orphanPhotos)
		return nil
	}
	if deleteCount != orphanPhotos {
		return fmt.Errorf("pediste borrar %d fotos, pero ahora hay %d huérfanas; no se ha borrado nada", deleteCount, orphanPhotos)
	}
	if kept == 0 {
		return errors.New("no se ha borrado nada, porque ninguna foto pertenece a una cuenta existente")
	}

	deleted := 0
	for _, f := range orphans {
		if err := photos.DeleteProfileImages(ctx, f.userID); err != nil {
			return fmt.Errorf("se han borrado %d de %d fotos y se ha parado en la cuenta %s; puedes repetirlo: %w", deleted, orphanPhotos, f.userID, err)
		}
		deleted += f.photos
	}
	fmt.Fprintf(out, "Borradas %d fotos.\n", deleted)
	return nil
}
