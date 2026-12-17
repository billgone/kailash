/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.plugin.pg.driver.PgSchemaDdlRewriter;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PgSchemaDdlRewriterTest {

  private static final String MEASURED_DUMP =
      """
      --
      -- PostgreSQL database dump
      --

      \\restrict iXuN1qFU3bpS0yIJ1hSuMoFC6oDfdCvGg3CIjI2OsiVA57wKVWcSbsUvvArIgJk

      -- Dumped from database version 18.4 (Debian 18.4-1.pgdg13+1)
      -- Dumped by pg_dump version 18.6 (Debian 18.6-3.pgdg12+1)

      SET statement_timeout = 0;
      SET lock_timeout = 0;
      SET idle_in_transaction_session_timeout = 0;
      SET transaction_timeout = 0;
      SET client_encoding = 'UTF8';
      SET standard_conforming_strings = on;
      SELECT pg_catalog.set_config('search_path', '', false);
      SET check_function_bodies = false;
      SET xmloption = content;
      SET client_min_messages = warning;
      SET row_security = off;

      --
      -- Name: probe1; Type: SCHEMA; Schema: -; Owner: -
      --

      CREATE SCHEMA probe1;


      --
      -- Name: order_status; Type: TYPE; Schema: probe1; Owner: -
      --

      CREATE TYPE probe1.order_status AS ENUM (
          'NEW',
          'PAID'
      );


      SET default_tablespace = '';

      SET default_table_access_method = heap;

      --
      -- Name: orders; Type: TABLE; Schema: probe1; Owner: -
      --

      CREATE TABLE probe1.orders (
          id bigint NOT NULL,
          code character varying(32) NOT NULL,
          status probe1.order_status DEFAULT 'NEW'::probe1.order_status NOT NULL,
          price numeric(10,2) NOT NULL,
          qty integer NOT NULL,
          total numeric(12,2) GENERATED ALWAYS AS ((price * (qty)::numeric)) STORED,
          attrs public.hstore,
          CONSTRAINT orders_qty_check CHECK ((qty > 0))
      );


      --
      -- Name: TABLE orders; Type: COMMENT; Schema: probe1; Owner: -
      --

      COMMENT ON TABLE probe1.orders IS 'orders table comment';


      --
      -- Name: open_orders; Type: VIEW; Schema: probe1; Owner: -
      --

      CREATE VIEW probe1.open_orders AS
       SELECT id,
          code
         FROM probe1.orders
        WHERE (status = 'NEW'::probe1.order_status);


      --
      -- Name: order_items; Type: TABLE; Schema: probe1; Owner: -
      --

      CREATE TABLE probe1.order_items (
          id integer NOT NULL,
          order_id bigint NOT NULL,
          note text
      );


      --
      -- Name: order_items_id_seq; Type: SEQUENCE; Schema: probe1; Owner: -
      --

      CREATE SEQUENCE probe1.order_items_id_seq
          AS integer
          START WITH 1
          INCREMENT BY 1
          NO MINVALUE
          NO MAXVALUE
          CACHE 1;


      --
      -- Name: order_items_id_seq; Type: SEQUENCE OWNED BY; Schema: probe1; Owner: -
      --

      ALTER SEQUENCE probe1.order_items_id_seq OWNED BY probe1.order_items.id;


      --
      -- Name: orders_id_seq; Type: SEQUENCE; Schema: probe1; Owner: -
      --

      ALTER TABLE probe1.orders ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
          SEQUENCE NAME probe1.orders_id_seq
          START WITH 1
          INCREMENT BY 1
          NO MINVALUE
          NO MAXVALUE
          CACHE 1
      );


      --
      -- Name: order_items id; Type: DEFAULT; Schema: probe1; Owner: -
      --

      ALTER TABLE ONLY probe1.order_items ALTER COLUMN id SET DEFAULT nextval('probe1.order_items_id_seq'::regclass);


      --
      -- Name: order_items order_items_pkey; Type: CONSTRAINT; Schema: probe1; Owner: -
      --

      ALTER TABLE ONLY probe1.order_items
          ADD CONSTRAINT order_items_pkey PRIMARY KEY (id);


      --
      -- Name: orders orders_code_key; Type: CONSTRAINT; Schema: probe1; Owner: -
      --

      ALTER TABLE ONLY probe1.orders
          ADD CONSTRAINT orders_code_key UNIQUE (code);


      --
      -- Name: orders orders_pkey; Type: CONSTRAINT; Schema: probe1; Owner: -
      --

      ALTER TABLE ONLY probe1.orders
          ADD CONSTRAINT orders_pkey PRIMARY KEY (id);


      --
      -- Name: idx_items_note; Type: INDEX; Schema: probe1; Owner: -
      --

      CREATE INDEX idx_items_note ON probe1.order_items USING btree (note);


      --
      -- Name: order_items order_items_order_id_fkey; Type: FK CONSTRAINT; Schema: probe1; Owner: -
      --

      ALTER TABLE ONLY probe1.order_items
          ADD CONSTRAINT order_items_order_id_fkey FOREIGN KEY (order_id) REFERENCES probe1.orders(id);


      --
      -- PostgreSQL database dump complete
      --

      \\unrestrict iXuN1qFU3bpS0yIJ1hSuMoFC6oDfdCvGg3CIjI2OsiVA57wKVWcSbsUvvArIgJk
      """;

  private static final String SOURCE = "probe1";

  private static final String TARGET = "kg_feedcafe";

  @Test
  void rewrite_stripsPsqlMetaCommandLines() {
    String out = PgSchemaDdlRewriter.rewrite(MEASURED_DUMP, SOURCE, TARGET);

    assertThat(out).doesNotContain("\\restrict").doesNotContain("\\unrestrict");
  }

  @Test
  void rewrite_stripsCreateSchemaStatement() {
    String out = PgSchemaDdlRewriter.rewrite(MEASURED_DUMP, SOURCE, TARGET);

    assertThat(out).doesNotContain("CREATE SCHEMA ");
  }

  @Test
  void rewrite_stripsSetSearchPathStatement() {
    String out = PgSchemaDdlRewriter.rewrite(MEASURED_DUMP, SOURCE, TARGET);

    assertThat(out).doesNotContain("set_config('search_path'");
  }

  @Test
  void rewrite_replacesSchemaQualifiedReferences_everywhere() {
    String out = PgSchemaDdlRewriter.rewrite(MEASURED_DUMP, SOURCE, TARGET);

    assertThat(out).doesNotContain(SOURCE + ".");
    assertThat(out)
        .contains("CREATE TABLE " + TARGET + ".orders (")
        .contains("CREATE TYPE " + TARGET + ".order_status AS ENUM (")
        .contains("REFERENCES " + TARGET + ".orders(id)")
        .contains(
            "ALTER SEQUENCE "
                + TARGET
                + ".order_items_id_seq OWNED BY "
                + TARGET
                + ".order_items.id")
        .contains("SEQUENCE NAME " + TARGET + ".orders_id_seq")
        .contains("CREATE VIEW " + TARGET + ".open_orders AS")
        .contains("CREATE INDEX idx_items_note ON " + TARGET + ".order_items")
        .contains("FROM " + TARGET + ".orders");

    assertThat(out)
        .contains("nextval('" + TARGET + ".order_items_id_seq'::regclass)")
        .contains("DEFAULT 'NEW'::" + TARGET + ".order_status");
  }

  @Test
  void rewrite_keepsPublicExtensionTypesUntouched() {
    String out = PgSchemaDdlRewriter.rewrite(MEASURED_DUMP, SOURCE, TARGET);

    assertThat(out).contains("attrs public.hstore");
  }

  @Test
  void rewrite_prefixCollision_notReplaced() {
    String dump = "CREATE TABLE kg_abcd.orders ();\n";

    String out = PgSchemaDdlRewriter.rewrite(dump, "kg_ab", "kg_target0");

    assertThat(out).isEqualTo("CREATE TABLE kg_abcd.orders ();\n");
  }

  @Test
  void rewrite_quotedIdentifierForm_replaced() {
    String dump = "CREATE TABLE \"src1\".\"t\" (\"c\" int);\n";

    String out = PgSchemaDdlRewriter.rewrite(dump, "src1", "tgt2");

    assertThat(out).isEqualTo("CREATE TABLE \"tgt2\".\"t\" (\"c\" int);\n");
  }

  @Test
  void rewrite_emptySchemaDump_onlyStrips() {
    String dump =
        """
        \\restrict tok123

        SET statement_timeout = 0;
        SELECT pg_catalog.set_config('search_path', '', false);
        SET client_encoding = 'UTF8';

        CREATE SCHEMA empty_probe;

        \\unrestrict tok123
        """;

    String out = PgSchemaDdlRewriter.rewrite(dump, "empty_probe", "kg_00000001");

    assertThat(out)
        .isEqualTo(
            """

            SET statement_timeout = 0;
            SET client_encoding = 'UTF8';


            """);
  }
}
