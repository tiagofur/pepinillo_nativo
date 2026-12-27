using System;
using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace Pepinillo.Core.Migrations
{
    /// <inheritdoc />
    public partial class AddFocusSessionRemoteId : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<Guid>(
                name: "RemoteId",
                table: "FocusSessions",
                type: "TEXT",
                nullable: true);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "RemoteId",
                table: "FocusSessions");
        }
    }
}
